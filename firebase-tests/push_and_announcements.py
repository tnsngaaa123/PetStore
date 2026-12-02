"""Check device registration and admin announcement permissions on local emulators."""
import argparse
import uuid
from commerce import Emulator


def run(api):
    uid, buyer = api.signup("push-buyer")
    _, other = api.signup("push-other")
    admin_uid, admin = api.signup("push-admin", "admin")
    path = f"Users/{uid}/PushDevices/{uuid.uuid4()}"
    device = {"token": "emulator-only-device-token-123456789", "enabled": True}

    def register(actor, data=device, expected=200, target=path):
        api.commit("register own push device", actor,
                   [api.write(target, data, server_time="updatedAt")], expected)

    register(None, expected=403)
    register(other, expected=403)
    register(buyer)
    api.get("owner reads device token", path, buyer)
    api.get("other user cannot read token", path, other, 403)
    api.get("admin cannot read another device token", path, admin, 403)
    api.list("owner lists own devices", f"Users/{uid}/PushDevices", buyer)
    api.list("other user cannot list devices", f"Users/{uid}/PushDevices", other, 403)
    register(buyer, device | {"enabled": False})
    register(buyer, device | {"token": "short"}, 403)
    register(buyer, device | {"enabled": "yes"}, 403)
    register(buyer, device | {"admin": True}, 403)
    register(buyer, expected=403, target=f"Users/{uid}/PushDevices/invalid-id")
    api.patch("device timestamp cannot be forged", path, buyer, device | {"updatedAt": "forged"}, 403)
    api.request("other user cannot remove device", "DELETE", api.docs + "/" + path, other, expect=403)
    api.request("owner unregisters device", "DELETE", api.docs + "/" + path, buyer)

    announcement = "Announcements/sale-" + api.prefix
    content = {"title": "Khuyến mãi cuối tuần", "body": "Ưu đãi mới cho khách hàng.",
               "createdBy": admin_uid, "status": "queued"}
    def publish(actor, fields=content, expected=200, suffix=""):
        api.commit("publish announcement", actor,
                   [api.write(announcement + suffix, fields, exists=False, server_time="createdAt")], expected)

    publish(None, expected=403)
    publish(buyer, expected=403)
    publish(admin)
    api.get("admin reads announcement history", announcement, admin)
    api.get("customer cannot read admin announcement state", announcement, buyer, 403)
    api.list("admin can list announcements", "Announcements", admin)
    api.list("customer cannot list announcements", "Announcements", buyer, 403)
    api.patch("admin cannot rewrite a submitted announcement", announcement, admin,
              {"body": "changed"}, 403, masked=True)
    api.patch("client cannot fake delivery completion", announcement, admin,
              {"status": "sent", "recipientCount": 100}, 403, masked=True)
    for index, fields in enumerate([
        content | {"title": ""}, content | {"body": ""}, content | {"title": "x" * 81},
        content | {"body": "x" * 501}, content | {"createdBy": uid}, content | {"status": "sent"},
        content | {"recipientCount": 10},
    ]):
        publish(admin, fields, 403, "-invalid-" + str(index))

    notice = f"Users/{uid}/Notifications/sale-{api.prefix}:announcement"
    message = {"kind": "announcement", "relatedId": "sale-" + api.prefix, "subject": content["title"],
               "title": content["title"], "body": content["body"], "read": False}
    api.commit("customer cannot impersonate a promotion sender", buyer,
               [api.write(notice, message, server_time="createdAt")], 403)
    api.commit("client admin cannot bypass the announcement fanout", admin,
               [api.write(notice, message, server_time="createdAt")], 403)
    api.commit("server places announcement in recipient inbox", "owner",
               [api.write(notice, message, server_time="createdAt")])
    api.get("recipient reads promotion", notice, buyer)
    api.get("another account cannot read recipient inbox", notice, other, 403)
    api.patch("recipient marks promotion read", notice, buyer, {"read": True}, masked=True)
    api.patch("recipient cannot rewrite promotion", notice, buyer, {"body": "fake"}, 403, masked=True)
    print(f"Push and announcement rules passed ({api.checked} HTTP checks).")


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
