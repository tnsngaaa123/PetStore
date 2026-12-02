"""Check shared-account sessions against the loopback Firebase emulators."""
import argparse
import concurrent.futures
import uuid
from commerce import Emulator, field, product, cart, order_body, checkout_writes


def second_session(api, uid):
    profile = api.get("read sign-in fixture", "Users/" + uid, "owner")
    email = field(profile, "email", "string")
    session = api.request("sign in on another device", "POST",
                          api.auth + "/accounts:signInWithPassword?key=emulator",
                          body={"email": email, "password": "demo-emulator-password",
                                "returnSecureToken": True})
    assert session["localId"] == uid
    return session["idToken"]


def run(api):
    uid, device_a = api.signup("shared-account")
    device_b = second_session(api, uid)
    _, admin = api.signup("shared-admin", "admin")

    api.patch("device B edits shared profile", "Users/" + uid, device_b,
              {"name": "Khách hàng trên máy B", "phone": "0909999999"}, masked=True)
    profile = api.get("device A sees device B profile", "Users/" + uid, device_a)
    assert field(profile, "name", "string") == "Khách hàng trên máy B"
    assert field(profile, "phone", "string") == "0909999999"
    api.patch("restore checkout fixture profile", "Users/" + uid, device_a,
              {"name": "Khách thử nghiệm", "phone": "0901234567"}, masked=True)

    key = "shared-product-" + api.prefix
    api.patch("create shared-cart product", "Products/" + key, admin, product(20000))
    api.patch("device A adds cart item", cart(uid, key), device_a, {"quantity": 2})
    assert field(api.get("device B reads shared cart", cart(uid, key), device_b), "quantity", "integer") == "2"
    api.patch("device B changes quantity", cart(uid, key), device_b, {"quantity": 3})
    assert field(api.get("device A reads changed quantity", cart(uid, key), device_a), "quantity", "integer") == "3"

    paths = [f"Users/{uid}/PushDevices/{uuid.uuid4()}" for _ in range(2)]
    for index, (path, token) in enumerate(zip(paths, [device_a, device_b])):
        api.commit("register a distinct device", token, [api.write(path, {
            "token": f"emulator-token-shared-device-{index}-123456789", "enabled": True},
            server_time="updatedAt")])
    devices = api.list("both registrations coexist", f"Users/{uid}/PushDevices", device_b)
    assert len(devices["documents"]) == 2
    api.request("device A unregisters only itself", "DELETE", api.docs + "/" + paths[0], device_a)
    api.get("device B registration remains", paths[1], device_b)
    api.get("device A registration was removed", paths[0], device_b, 404)

    notice = f"Users/{uid}/Notifications/shared-{api.prefix}:care_created"
    api.commit("seed server notice", "owner", [api.write(notice, {
        "kind": "care_created", "relatedId": "shared-" + api.prefix, "subject": "Milo", "read": False},
        server_time="createdAt")])
    assert field(api.get("device B sees shared inbox", notice, device_b), "read", "boolean") is False
    api.patch("device A reads notice", notice, device_a, {"read": True}, masked=True)
    assert field(api.get("device B sees read state", notice, device_b), "read", "boolean") is True

    api.patch("prepare shared checkout", cart(uid, key), device_a, {"quantity": 2})
    lines = {key: {"productName": product(20000)["name"], "price": 20000, "quantity": 2}}
    orders = ["shared-order-" + api.prefix + suffix for suffix in ["-a", "-b"]]
    body = order_body(uid, lines, "")
    writes = [checkout_writes(api, order_id, uid, body, {key: 18}) for order_id in orders]

    def checkout(index):
        return api.request("simultaneous device checkout", "POST", api.docs + ":commit",
                           [device_a, device_b][index], {"writes": writes[index]},
                           expect=(200, 400, 403, 404, 409, 412))

    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(checkout, range(2)))
    assert sum("commitTime" in result for result in results) == 1
    assert field(api.get("stock deducted once", "Products/" + key, device_b), "stock", "integer") == "18"
    stored = [api.get("read checkout result on another device", "Orders/" + order_id, device_b,
                      expect=(200, 404)) for order_id in orders]
    assert sum("fields" in result for result in stored) == 1
    print(f"Multi-device integration passed ({api.checked} HTTP checks, two sign-in sessions and concurrent checkout).")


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
