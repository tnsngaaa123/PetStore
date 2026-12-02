"""Verify bulk read operations and their account boundaries on loopback emulators."""
import argparse
from commerce import Emulator, field


def run(api):
    uid, user = api.signup("bulk-reader")
    _, other = api.signup("bulk-other")
    _, admin = api.signup("bulk-admin", "admin")
    for collection, actor, root in [("Notifications", user, api.docs + "/Users/" + uid),
                                     ("AdminNotifications", admin, api.docs)]:
        prefix = f"Users/{uid}/Notifications" if collection == "Notifications" else "AdminNotifications"
        paths = [f"{prefix}/{api.prefix}-{index}:care_accepted" for index in range(405)]
        for start in range(0, len(paths), 400):
            api.commit("seed unread inbox page", "owner", [api.write(path, {
                "kind": "care_accepted", "relatedId": f"{api.prefix}-{index}", "subject": "Miu", "read": False,
            }, server_time="createdAt") for index, path in enumerate(paths[start:start + 400], start)])
        query = {"structuredQuery": {"from": [{"collectionId": collection}], "where": {
            "fieldFilter": {"field": {"fieldPath": "read"}, "op": "EQUAL", "value": {"booleanValue": False}}}}}
        api.request("another user cannot query this inbox", "POST", root + ":runQuery", other, query, 403)
        documents = [row["document"] for row in api.request("query all unread notices", "POST", root + ":runQuery", actor, query)
                     if "document" in row]
        assert len(documents) == 405
        for start in range(0, len(paths), 400):
            api.commit("mark unread notices read in bounded batch", actor,
                       [api.write(path, {"read": True}, mask=["read"], exists=True) for path in paths[start:start + 400]])
        remaining = api.request("query unread after bulk operation", "POST", root + ":runQuery", actor, query)
        assert not any("document" in row for row in remaining)
        for path in [paths[0], paths[-1]]:
            document = api.get("read status changed and content retained", path, actor)
            assert field(document, "read", "boolean") is True
            assert field(document, "subject", "string") == "Miu"
        api.patch("bulk operation cannot rewrite content", paths[0], actor, {"subject": "forged"}, 403, masked=True)
    print(f"Bulk inbox reads passed: 405 user + 405 admin notifications ({api.checked} HTTP checks).")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", default="demo-petstore")
    parser.add_argument("--firestore-port", type=int, default=8080)
    parser.add_argument("--auth-port", type=int, default=9099)
    args = parser.parse_args()
    api = Emulator(args.project, args.firestore_port, args.auth_port)
    try:
        run(api)
    finally:
        api.cleanup()
