"""Verify atomic order cancellation and legacy status compatibility on local emulators."""
import argparse
from commerce import Emulator, field, product, cart, claimed, order_body, checkout_writes

CANCELLED = "Đã hủy"


def cancellation_writes(api, order_id, uid, stocks, code="", usage=0):
    writes = [api.write("Orders/" + order_id, {"status": CANCELLED}, mask=["status"], exists=True)]
    writes += [api.write("Products/" + key, {"stock": value, "lastOrderId": order_id},
                         mask=["stock", "lastOrderId"], exists=True) for key, value in stocks.items()]
    if code:
        writes.append(api.write("Vouchers/" + code, {"currentUsage": usage, "lastOrderId": order_id},
                                mask=["currentUsage", "lastOrderId"], exists=True))
    notice = f"Users/{uid}/Notifications/{order_id}:order_cancelled"
    writes.append(api.write(notice, {"kind": "order_cancelled", "relatedId": order_id,
                                    "subject": order_id, "read": False}, server_time="createdAt"))
    return writes


def run(api):
    uid, buyer = api.signup("cancel-buyer")
    other_uid, other = api.signup("cancel-other")
    _, admin = api.signup("cancel-admin", "admin")
    code = "CANCEL-" + api.prefix.upper()
    api.patch("create voucher", "Vouchers/" + code, admin, {
        "code": code, "description": "Test", "discountValue": 12000, "minSubtotal": 0,
        "maxUsage": 10, "currentUsage": 0, "active": True,
    })
    api.patch("claim voucher", claimed(uid, code), buyer, {"code": code})
    for index, status in enumerate(["Đang chờ tiếp nhận", "Chờ duyệt", "Chờ tiếp nhận"]):
        ids = [f"cancel-{api.prefix}-{index}-{line}" for line in range(5)]
        items = {key: {"productName": "Hạt dinh dưỡng thử nghiệm", "price": 20000, "quantity": 2}
                 for key in ids}
        for key in ids:
            api.patch("create product", "Products/" + key, admin, product(20000))
            api.patch("add cart", cart(uid, key), buyer, {"quantity": 2})
        order_id = f"cancel-order-{api.prefix}-{index}"
        body = order_body(uid, items, code)
        api.commit("checkout before cancellation", buyer,
                   checkout_writes(api, order_id, uid, body, dict.fromkeys(ids, 18)))
        if index:
            api.patch("load existing label-style order", "Orders/" + order_id, "owner",
                      {"status": status}, masked=True)
        # A second shopper checks out the same product and voucher before the first order is cancelled.
        api.patch("another shopper claims voucher", claimed(other_uid, code), other, {"code": code})
        api.patch("another shopper sets cart", cart(other_uid, ids[0]), other, {"quantity": 3})
        another_id = order_id + "-other"
        another = order_body(other_uid, {ids[0]: items[ids[0]] | {"quantity": 3}}, code)
        api.commit("another shopper consumes stock and voucher", other,
                   checkout_writes(api, another_id, other_uid, another, {ids[0]: 15}, voucher_uses=2))
        restored = dict.fromkeys(ids, 20) | {ids[0]: 17}
        good = cancellation_writes(api, order_id, uid, restored, code, 1)
        api.patch("cannot cancel without restoring resources", "Orders/" + order_id, admin,
                  {"status": CANCELLED}, 403, masked=True)
        api.commit("buyer cannot cancel as admin", buyer, good, 403)
        api.commit("another buyer cannot cancel", other, good, 403)
        api.commit("cannot omit one product refund", admin, good[:2] + good[3:], 403)
        bad = cancellation_writes(api, order_id, uid, restored | {ids[0]: 999}, code, 1)
        api.commit("cannot restore a forged stock amount", admin, bad, 403)
        api.commit("cannot omit voucher refund", admin, [w for w in good
                   if not w.get("update", {}).get("name", "").endswith("Vouchers/" + code)], 403)
        bad = cancellation_writes(api, order_id, uid, restored, code, 0)
        api.commit("cannot over-refund a shared voucher", admin, bad, 403)
        api.commit("admin cancels five lines and shared voucher atomically", admin, good)
        assert field(api.get("owner sees cancellation", "Orders/" + order_id, buyer), "status", "string") == CANCELLED
        for key, stock in restored.items():
            assert field(api.get("restored stock", "Products/" + key, buyer), "stock", "integer") == str(stock)
        assert field(api.get("only one use restored", "Vouchers/" + code, buyer), "currentUsage", "integer") == "1"
        assert field(api.get("other order remains pending", "Orders/" + another_id, other), "status", "string") == "Đang chờ tiếp nhận"
        notice = f"Users/{uid}/Notifications/{order_id}:order_cancelled"
        api.get("owner can read cancellation notice", notice, buyer)
        api.get("another user cannot read notice", notice, other, 403)
        api.commit("cannot refund cancelled order twice", admin, good, 403)
        api.patch("cancelled order cannot ship", "Orders/" + order_id, admin,
                  {"status": "Đang vận chuyển"}, 403, masked=True)
        api.patch("admin can still edit a returned product", "Products/" + ids[0], admin,
                  {"description": "Updated after cancellation"}, masked=True)
        api.patch("admin can still edit a returned voucher", "Vouchers/" + code, admin,
                  {"description": "Updated after cancellation"}, masked=True)
        api.commit("second order can independently return remaining reservation", admin,
                   cancellation_writes(api, another_id, other_uid, {ids[0]: 20}, code, 0))
        assert field(api.get("both orders returned stock once", "Products/" + ids[0], buyer), "stock", "integer") == "20"
        assert field(api.get("both orders returned voucher uses once", "Vouchers/" + code, buyer), "currentUsage", "integer") == "0"

    key = f"cancel-plain-{api.prefix}"
    api.patch("create plain product", "Products/" + key, admin, product(20000))
    for suffix, state in [("pending", "Đang chờ tiếp nhận"), ("shipping", "Đang giao"), ("done", "Thành công")]:
        order_id = f"cancel-plain-{api.prefix}-{suffix}"
        api.patch("set cart", cart(uid, key), buyer, {"quantity": 1})
        body = order_body(uid, {key: {"productName": "Hạt dinh dưỡng thử nghiệm", "price": 20000, "quantity": 1}}, "")
        stock = int(field(api.get("read stock", "Products/" + key, buyer), "stock", "integer"))
        api.commit("checkout without voucher", buyer, checkout_writes(api, order_id, uid, body, {key: stock - 1}))
        if suffix != "pending":
            api.patch("set historical status", "Orders/" + order_id, "owner", {"status": state}, masked=True)
        writes = cancellation_writes(api, order_id, uid, {key: stock})
        api.commit("only pending order can cancel", admin, writes, 200 if suffix == "pending" else 403)
        if suffix == "shipping":
            api.patch("label-style shipping can complete", "Orders/" + order_id, admin,
                      {"status": "Đã giao"}, masked=True)
    print(f"Order cancellation integration passed ({api.checked} HTTP checks plus content assertions).")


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
