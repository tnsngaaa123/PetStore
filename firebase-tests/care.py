"""Pet-care integration checks against loopback Firebase emulators only."""
import argparse
import json
import urllib.error
import urllib.parse
import urllib.request
import uuid


def firebase_value(value):
    if isinstance(value, int):
        return {"integerValue": str(value)}
    if isinstance(value, float):
        return {"doubleValue": value}
    if isinstance(value, str):
        return {"stringValue": value}
    raise ValueError(f"Unsupported test field type: {type(value)}")


def firestore_fields(values):
    return {key: firebase_value(value) for key, value in values.items()}


class Emulators:
    def __init__(self, project, firestore_port, auth_port):
        self.client = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        self.docs_url = f"http://127.0.0.1:{firestore_port}/v1/projects/{project}/databases/(default)/documents"
        self.doc_name = f"projects/{project}/databases/(default)/documents"
        self.auth_url = f"http://127.0.0.1:{auth_port}/identitytoolkit.googleapis.com/v1"
        self.fixture_prefix = uuid.uuid4().hex[:12]
        self.checks = 0

    def request(self, label, method, url, token=None, data=None, expect=200):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        body = None if data is None else json.dumps(data).encode("utf-8")
        request = urllib.request.Request(url, data=body, headers=headers, method=method)
        try:
            with self.client.open(request, timeout=25) as response:
                code, text = response.status, response.read().decode("utf-8")
        except urllib.error.HTTPError as error:
            code, text = error.code, error.read().decode("utf-8")
        if code != expect:
            raise AssertionError(f"{label} returned HTTP {code} (expected {expect})\n{text[:700]}")
        self.checks += 1
        return json.loads(text) if text else None

    def signup(self, role):
        return self.request(
            f"local {role} test signup", "POST", self.auth_url + "/accounts:signUp?key=emulator",
            data={
                "email": f"{self.fixture_prefix}-{role}@petstore.test",
                "password": "petstore-emulator-only-6789",
                "returnSecureToken": True,
            },
        )

    def profile(self, token, uid, role):
        self.request("initialize role fixture", "PATCH", f"{self.docs_url}/Users/{uid}", token,
                     {"fields": firestore_fields({"role": role, "uid": uid})})

    def get(self, label, path, token=None, expect=200):
        return self.request(label, "GET", self.docs_url + "/" + path, token, expect=expect)

    def patch(self, label, path, token, data, expect=200):
        return self.request(label, "PATCH", self.docs_url + "/" + path, token,
                            {"fields": firestore_fields(data)}, expect)

    def update(self, label, path, token, changes, expect=200):
        params = [("updateMask.fieldPaths", key) for key in changes]
        params.append(("currentDocument.exists", "true"))
        url = self.docs_url + "/" + path + "?" + urllib.parse.urlencode(params)
        return self.request(label, "PATCH", url, token,
                            {"fields": firestore_fields(changes)}, expect)

    def delete(self, label, path, token, expect=200):
        return self.request(label, "DELETE", self.docs_url + "/" + path, token, expect=expect)

    def query(self, label, token, where=None, expect=200):
        query = {"from": [{"collectionId": "pet_records"}]}
        if where:
            key, value = where
            query["where"] = {"fieldFilter": {
                "field": {"fieldPath": key}, "op": "EQUAL", "value": firebase_value(value),
            }}
        return self.request(label, "POST", self.docs_url + ":runQuery", token,
                            {"structuredQuery": query}, expect)

    def begin(self, token):
        return self.request("begin care transaction", "POST", self.docs_url + ":beginTransaction",
                            token, {})["transaction"]

    def batch_get(self, path, token, transaction):
        return self.request(
            "transaction get care record", "POST", self.docs_url + ":batchGet", token,
            {"documents": [self.doc_name + "/" + path], "transaction": transaction},
        )

    def commit(self, label, token, transaction, path, fields=None, update_mask=None):
        name = self.doc_name + "/" + path
        if fields is None:
            write = {"delete": name}
        else:
            write = {"update": {"name": name, "fields": firestore_fields(fields)}}
        if update_mask:
            write["updateMask"] = {"fieldPaths": update_mask}
        return self.request(label, "POST", self.docs_url + ":commit", token,
                            {"writes": [write], "transaction": transaction})


PENDING = "đang chờ tiếp nhận"
CARING = "đang chăm sóc"
REJECTED = "bị từ chối"
COMPLETED = "đã hoàn tất"


def path():
    return "pet_records/" + str(uuid.uuid4())


def fixture(uid, **overrides):
    fields = {
        "ownerUid": uid, "petName": "Milo", "petBreed": "Mèo Anh lông ngắn",
        "petAge": 2, "medicalHistory": "Không",
        "branchName": "(HCM) Chi nhánh Quận 1", "sendMethod": "Tự mang đến",
        "postCareMethod": "Đến đón về", "foodType": "Sữa bột Bio",
        "foodPrice": 60000.0, "startDate": "19/11/2026", "endDate": "20/11/2026",
        "imageUrl": "data:image/jpeg;base64,/9j/2Q==", "distance": -1.0,
        "totalCost": 220000.0, "status": PENDING,
    }
    return fields | overrides


def has_path(results, expected_path):
    return any(row.get("document", {}).get("name", "").endswith("/" + expected_path)
               for row in results)


def field(document, name):
    return document["fields"][name]["stringValue"]


def run(args):
    api = Emulators(args.project, args.firestore_port, args.auth_port)
    user = api.signup("user")
    another = api.signup("another")
    admin = api.signup("admin")
    uid, outsider_uid, admin_uid = (actor["localId"] for actor in (user, another, admin))
    owner, outsider, manager = (actor["idToken"] for actor in (user, another, admin))
    api.profile("owner", uid, "user")
    api.profile("owner", outsider_uid, "user")
    api.profile("owner", admin_uid, "admin")

    api.update("seed customer contact", f"Users/{uid}", "owner",
               {"name": "Nguyễn Minh An", "phone": "0901234567",
                "address": "12 Nguyễn Huệ, Quận 1, TP. Hồ Chí Minh"})
    customer = api.get("admin reads linked customer contact", f"Users/{uid}", manager)
    assert field(customer, "name") == "Nguyễn Minh An"
    assert field(customer, "phone") == "0901234567"
    assert field(customer, "address") == "12 Nguyễn Huệ, Quận 1, TP. Hồ Chí Minh"
    api.get("outsider cannot read customer contact", f"Users/{uid}", outsider, 403)
    api.get("signed out cannot read customer contact", f"Users/{uid}", expect=403)
    api.update("admin cannot edit another customer", f"Users/{uid}", manager, {"phone": "0909999999"}, 403)
    api.request("admin cannot list all user profiles", "POST", api.docs_url + ":runQuery", manager,
                {"structuredQuery": {"from": [{"collectionId": "Users"}]}}, expect=403)

    # Mirror the mobile worker's first sync: it reads a missing document inside a transaction.
    record = path()
    tx = api.begin(owner)
    missing = api.batch_get(record, owner, tx)
    assert missing[0]["missing"].endswith(record), "Expected a missing own transaction read"
    api.commit("owner creates pending care record", owner, tx, record, fixture(uid))

    assert field(api.get("owner reads record", record, owner), "status") == PENDING
    api.get("outsider cannot read record", record, outsider, 403)
    api.get("signed-out visitor cannot read record", record, expect=403)
    assert has_path(api.query("owner lists by UID", owner, ("ownerUid", uid)), record)
    assert not has_path(api.query("outsider lists their own records", outsider,
                                  ("ownerUid", outsider_uid)), record)
    api.query("outsider cannot query owner UID", outsider, ("ownerUid", uid), 403)
    api.query("owner cannot query the entire collection", owner, expect=403)
    api.query("signed-out visitor cannot query", None, ("ownerUid", uid), 403)
    assert has_path(api.query("admin lists pending records", manager, ("status", PENDING)), record)

    api.patch("cannot create record for another UID", path(), outsider, fixture(uid), 403)
    api.patch("cannot create with an approved status", path(), owner, fixture(uid, status=CARING), 403)
    api.update("outsider cannot edit pending record", record, outsider, {"petName": "Changed"}, 403)
    api.update("owner cannot transfer care ownership", record, owner, {"ownerUid": outsider_uid}, 403)
    api.update("owner cannot approve own pending record", record, owner, {"status": CARING}, 403)
    api.update("owner cannot reject own pending record", record, owner, {"status": REJECTED}, 403)
    api.update("owner cannot pick up early while pending", record, owner, {"status": COMPLETED}, 403)
    api.delete("outsider cannot cancel pending record", record, outsider, 403)

    tx = api.begin(owner)
    assert field(api.batch_get(record, owner, tx)[0]["found"], "status") == PENDING
    api.commit("owner syncs pending offline edit", owner, tx, record, fixture(uid, petName="Milo đã sửa"))
    assert field(api.get("admin sees the edited record", record, manager), "petName") == "Milo đã sửa"
    api.update("admin cannot alter pet details while approving", record, manager,
               {"status": CARING, "petName": "Invalid edit"}, 403)

    tx = api.begin(manager)
    assert field(api.batch_get(record, manager, tx)[0]["found"], "status") == PENDING
    api.commit("admin approves pending care", manager, tx, record, {"status": CARING}, ["status"])
    assert field(api.get("owner sees approved status", record, owner), "status") == CARING
    api.patch("stale pending edit cannot override approval", record, owner, fixture(uid, petName="Stale"), 403)
    api.delete("cannot cancel a caring record", record, owner, 403)
    api.update("admin cannot reject an approved record", record, manager, {"status": REJECTED}, 403)
    api.update("early pickup cannot alter care fields", record, owner,
               {"status": COMPLETED, "petName": "Invalid edit"}, 403)

    api.update("owner cannot complete active care", record, owner, {"status": COMPLETED}, 403)
    tx = api.begin(owner)
    assert field(api.batch_get(record, owner, tx)[0]["found"], "status") == CARING
    request = {"earlyPickupState": "requested", "earlyPickupRequestId": "milo-first"}
    api.commit("owner requests early pickup", owner, tx, record, request, list(request))
    assert field(api.get("care continues until reviewed", record, owner), "status") == CARING
    assert has_path(api.query("admin sees early pickup queue", manager,
                              ("earlyPickupState", "requested")), record)
    api.update("owner cannot approve a request", record, owner,
               {"status": COMPLETED, "earlyPickupState": "approved"}, 403)
    api.update("another user cannot decline request", record, outsider,
               {"earlyPickupState": "declined"}, 403)
    api.update("admin must resolve the pending request", record, manager, {"status": COMPLETED}, 403)
    api.update("admin declines early pickup", record, manager, {"earlyPickupState": "declined"})
    assert field(api.get("care continues after decline", record, owner), "status") == CARING
    api.update("owner cannot reuse the previous request ID", record, owner, request, 403)
    api.update("owner may submit a new request", record, owner,
               request | {"earlyPickupRequestId": "milo-second"})
    api.update("owner cannot replace a pending request", record, owner,
               {"earlyPickupRequestId": "milo-third"}, 403)
    api.update("admin approves early pickup", record, manager,
               {"earlyPickupState": "approved", "status": COMPLETED})
    assert field(api.get("owner sees completed care status", record, owner), "status") == COMPLETED
    api.update("cannot return completed care to pending", record, owner, {"status": PENDING}, 403)

    admin_early = path()
    api.patch("create a second care record", admin_early, owner, fixture(uid))
    api.update("admin cannot finish pending care", admin_early, manager, {"status": COMPLETED}, 403)
    api.update("admin starts second care", admin_early, manager, {"status": CARING})
    api.update("admin cannot alter care fields when finishing", admin_early, manager,
               {"status": COMPLETED, "petName": "Invalid edit"}, 403)
    tx = api.begin(manager)
    assert field(api.batch_get(admin_early, manager, tx)[0]["found"], "status") == CARING
    api.commit("admin finishes active care early", manager, tx, admin_early, {"status": COMPLETED}, ["status"])
    assert field(api.get("owner sees admin completion", admin_early, owner), "status") == COMPLETED
    assert has_path(api.query("admin sees completed care in its new list", manager,
                              ("status", COMPLETED)), admin_early)
    api.update("admin cannot reopen completed care", admin_early, manager, {"status": CARING}, 403)

    rejected = path()
    api.patch("create pending record to reject", rejected, owner, fixture(uid))
    api.update("admin rejects pending care", rejected, manager, {"status": REJECTED})
    assert field(api.get("owner sees rejected status", rejected, owner), "status") == REJECTED
    api.update("cannot edit a rejected record", rejected, owner, {"petName": "Invalid edit"}, 403)

    cancelled = path()
    api.patch("create pending record to cancel", cancelled, owner, fixture(uid))
    tx = api.begin(owner)
    assert field(api.batch_get(cancelled, owner, tx)[0]["found"], "status") == PENDING
    api.commit("owner cancels pending record", owner, tx, cancelled)
    api.get("cancelled record is absent", cancelled, owner, 404)
    assert not has_path(api.query("cancelled record is absent from owner listing", owner,
                                  ("ownerUid", uid)), cancelled)
    assert not has_path(api.query("resolved records are absent from admin queue", manager,
                                  ("status", PENDING)), record)
    print(f"Care rules integration passed ({api.checks} HTTP checks and content assertions).")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", default="demo-petstore")
    parser.add_argument("--firestore-port", type=int, default=8080)
    parser.add_argument("--auth-port", type=int, default=9099)
    run(parser.parse_args())
