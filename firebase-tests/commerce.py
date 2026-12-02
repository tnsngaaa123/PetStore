"""Exercise PetStore commerce rules against the loopback Firebase emulators."""
import argparse
import copy
import json
import urllib.error
import urllib.parse
import urllib.request
import uuid


PENDING = "Đang chờ tiếp nhận"
SHIPPING = "Đang vận chuyển"
DELIVERED = "Đã giao"
FEE = 26000
DISCOUNT = 12000
MAX_LINES = 5
PRODUCT_NAME = "Hạt dinh dưỡng thử nghiệm"
BUYER = {"name": "Khách thử nghiệm", "phone": "0901234567",
         "address": "1 Nguyễn Huệ, Bến Nghé, Quận 1, Thành phố Hồ Chí Minh", "shipFee": FEE}
OWNER = "owner"


def firestore_value(value):
    if isinstance(value, bool):
        return {"booleanValue": value}
    if isinstance(value, int):
        return {"integerValue": str(value)}
    if isinstance(value, float):
        return {"doubleValue": value}
    if isinstance(value, str):
        return {"stringValue": value}
    if isinstance(value, list):
        return {"arrayValue": {"values": [firestore_value(element) for element in value]}}
    if isinstance(value, dict):
        return {"mapValue": {"fields": firestore_fields(value)}}
    raise TypeError(type(value))


def firestore_fields(data):
    return {name: firestore_value(value) for name, value in data.items()}


def field(document, name, kind):
    return document["fields"][name][kind + "Value"]


class Emulator:
    def __init__(self, project, firestore_port, auth_port):
        if not project.startswith("demo-"):
            raise ValueError("Use a demo-* project ID for this emulator fixture.")
        self.client = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        self.doc_prefix = f"projects/{project}/databases/(default)/documents"
        self.docs = f"http://127.0.0.1:{firestore_port}/v1/{self.doc_prefix}"
        self.auth = f"http://127.0.0.1:{auth_port}/identitytoolkit.googleapis.com/v1"
        self.prefix = uuid.uuid4().hex[:10]
        self.docs_to_remove = set()
        self.users_to_remove = []
        self.checked = 0

    def request(self, label, method, url, token=None, body=None, expect=200):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        payload = json.dumps(body).encode("utf-8") if body is not None else None
        request = urllib.request.Request(url, data=payload, headers=headers, method=method)
        try:
            with self.client.open(request, timeout=25) as response:
                code, text = response.status, response.read().decode("utf-8")
        except urllib.error.HTTPError as error:
            code, text = error.code, error.read().decode("utf-8")
        accepted = expect if isinstance(expect, tuple) else (expect,)
        if code not in accepted:
            raise AssertionError(f"{label} returned HTTP {code}; expected {accepted}.\n{text[:900]}")
        self.checked += 1
        return json.loads(text) if text else None

    def signup(self, name, role="user"):
        email = f"commerce-{self.prefix}-{name}@petstore.test"
        actor = self.request("sign up " + name, "POST", self.auth + "/accounts:signUp?key=emulator",
                             body={"email": email, "password": "demo-emulator-password", "returnSecureToken": True})
        uid, token = actor["localId"], actor["idToken"]
        self.users_to_remove.append(token)
        profile = {"role": role, "name": BUYER["name"], "email": email, "age": "", "gender": "",
                   "phone": BUYER["phone"], "address": BUYER["address"]}
        self.patch("create profile " + name, "Users/" + uid, OWNER if role == "admin" else token, profile)
        self.patch("set shipping profile", "Users/" + uid, token, {
            "shipFee": FEE, "province": "Thành phố Hồ Chí Minh", "district": "Quận 1",
            "ward": "Bến Nghé", "street_address": "1 Nguyễn Huệ",
        }, masked=True)
        return uid, token

    def patch(self, label, path, token, data, expect=200, masked=False):
        self.docs_to_remove.add(path)
        url = self.docs + "/" + path
        if masked:
            params = [("updateMask.fieldPaths", name) for name in data]
            params.append(("currentDocument.exists", "true"))
            url += "?" + urllib.parse.urlencode(params)
        return self.request(label, "PATCH", url, token, {"fields": firestore_fields(data)}, expect)

    def get(self, label, path, token=None, expect=200):
        return self.request(label, "GET", self.docs + "/" + path, token, expect=expect)

    def list(self, label, collection, token=None, expect=200):
        return self.request(label, "GET", self.docs + "/" + collection, token, expect=expect)

    def write(self, path, data=None, *, mask=None, exists=None, server_time=None):
        self.docs_to_remove.add(path)
        name = self.doc_prefix + "/" + path
        result = {"delete": name} if data is None else {
            "update": {"name": name, "fields": firestore_fields(data)},
        }
        if mask:
            result["updateMask"] = {"fieldPaths": mask}
        if exists is not None:
            result["currentDocument"] = {"exists": exists}
        if server_time:
            result["updateTransforms"] = [{"fieldPath": server_time, "setToServerValue": "REQUEST_TIME"}]
        return result

    def begin(self, token):
        return self.request("begin checkout transaction", "POST", self.docs + ":beginTransaction",
                            token, {})["transaction"]

    def batch_get(self, label, paths, token, tx):
        return self.request(label, "POST", self.docs + ":batchGet", token, {
            "transaction": tx, "documents": [self.doc_prefix + "/" + path for path in paths],
        })

    def commit(self, label, token, writes, expect=200, tx=None):
        data = {"writes": writes}
        if tx:
            data["transaction"] = tx
        return self.request(label, "POST", self.docs + ":commit", token, data, expect)

    def query(self, label, token, uid=None, expect=200):
        query = {"from": [{"collectionId": "Orders"}]}
        if uid:
            query["where"] = {"fieldFilter": {"field": {"fieldPath": "ownerUid"},
                                             "op": "EQUAL", "value": firestore_value(uid)}}
        return self.request(label, "POST", self.docs + ":runQuery", token, {"structuredQuery": query}, expect)

    def cleanup(self):
        for path in sorted(self.docs_to_remove, key=lambda item: item.count("/"), reverse=True):
            self.request("remove emulator fixture", "DELETE", self.docs + "/" + path, OWNER, expect=(200, 404))
        for token in self.users_to_remove:
            self.request("remove emulator account", "POST", self.auth + "/accounts:delete?key=emulator",
                         body={"idToken": token})


def product(price, stock=20):
    return {"name": PRODUCT_NAME, "description": "Mã kiểm tra", "price": price, "stock": stock,
            "category": "Thức ăn", "active": True, "imageUrl": "data:image/jpeg;base64,/9j/2Q=="}


def cart(uid, product_id):
    return f"Users/{uid}/Cart/{product_id}"


def claimed(uid, code):
    return f"Users/{uid}/OwnedVouchers/{code}"


def order_body(uid, lines, code):
    subtotal = sum(line["price"] * line["quantity"] for line in lines.values())
    discount = DISCOUNT if code else 0
    return {"ownerUid": uid, "recipientName": BUYER["name"], "phone": BUYER["phone"],
            "address": BUYER["address"], "status": PENDING, "subTotal": subtotal,
            "shipFee": FEE, "discountAmount": discount, "totalAmount": subtotal + FEE - discount,
            "voucherCode": code, "productIds": list(lines), "items": lines}


def checkout_writes(api, order_id, uid, order, stocks, voucher_uses=1):
    writes = [api.write("Orders/" + order_id, order, exists=False, server_time="createdAt")]
    for product_id in order["productIds"]:
        writes.append(api.write("Products/" + product_id, {"stock": stocks[product_id], "lastOrderId": order_id},
                                mask=["stock", "lastOrderId"], exists=True))
        writes.append(api.write(cart(uid, product_id), exists=True))
    if order["voucherCode"] and voucher_uses is not None:
        writes.append(api.write("Vouchers/" + order["voucherCode"], {
            "currentUsage": voucher_uses, "lastOrderId": order_id,
        }, mask=["currentUsage", "lastOrderId"], exists=True))
    return writes


def includes(rows, document_path):
    return any(row.get("document", {}).get("name", "").endswith("/" + document_path) for row in rows)


def run(api):
    uid, buyer = api.signup("buyer")
    other_uid, other = api.signup("other")
    _, manager = api.signup("manager", "admin")
    profile_path = "Users/" + uid
    api.get("other user cannot read buyer profile", profile_path, other, 403)
    api.patch("buyer cannot grant themselves admin privileges", profile_path, buyer,
              {"role": "admin"}, 403, True)
    avatar = "data:image/jpeg;base64,/9j/2Q=="
    api.patch("buyer updates avatar and notifications", profile_path, buyer,
              {"avatarBase64": avatar, "notifications_enabled": False}, masked=True)
    profile = api.get("buyer reads saved profile settings", profile_path, buyer)
    assert field(profile, "avatarBase64", "string") == avatar
    assert field(profile, "notifications_enabled", "boolean") is False
    api.patch("external avatar URL is rejected", profile_path, buyer,
              {"avatarBase64": "https://example.invalid/avatar.jpg"}, 403, True)
    api.patch("shipping tier cannot be set independently of address", profile_path, buyer,
              {"shipFee": 40000}, 403, True)
    api.patch("province and formatted address must match", profile_path, buyer,
              {"province": "Hà Nội", "shipFee": 40000}, 403, True)

    code = "GIFT-" + api.prefix.upper()
    voucher_path = "Vouchers/" + code
    voucher = {"code": code, "description": "Mã kiểm tra", "discountValue": DISCOUNT, "minSubtotal": 50000,
               "maxUsage": 1, "currentUsage": 0, "active": True}
    api.patch("ordinary user cannot create a voucher", voucher_path, buyer, voucher, 403)
    api.patch("admin creates a voucher", voucher_path, manager, voucher)
    assert any(row["name"].endswith("/" + voucher_path) for row in
               api.list("admin can list vouchers", "Vouchers", manager)["documents"])
    api.patch("admin can update voucher description", voucher_path, manager,
              {"description": "Đã sửa"}, masked=True)
    api.get("user can validate known voucher code", voucher_path, buyer)
    api.list("non-admin cannot list gift codes", "Vouchers", buyer, 403)
    api.patch("user claims a voucher", claimed(uid, code), buyer, {"code": code})
    api.get("other user cannot read voucher ownership", claimed(uid, code), other, 403)

    items = {}
    stocks = {}
    for index in range(MAX_LINES):
        pid = f"test-{api.prefix}-{index}"
        price = 20000 + 1000 * index
        quantity = index + 1
        # The old Android admin app stored whole prices as doubles.
        legacy = index == MAX_LINES - 1
        api.patch("create catalog product", "Products/" + pid, OWNER if legacy else manager,
                  product(float(price) if legacy else price))
        api.patch("buyer sets own cart item", cart(uid, pid), buyer, {"quantity": quantity})
        items[pid] = {"productName": PRODUCT_NAME, "price": price, "quantity": quantity}
        stocks[pid] = 20 - quantity

    first_id = next(iter(items))
    spare = f"test-{api.prefix}-spare"
    api.patch("admin creates unselected catalog product", "Products/" + spare, manager, product(10000))
    api.patch("buyer adds an unselected cart item", cart(uid, spare), buyer, {"quantity": 1})
    api.get("other user cannot read buyer cart", cart(uid, first_id), other, 403)
    api.patch("other user cannot edit buyer cart", cart(uid, first_id), other, {"quantity": 1}, 403)
    api.patch("zero quantity is rejected", cart(uid, first_id), buyer, {"quantity": 0}, 403)
    api.patch("non-admin cannot change product data", "Products/" + first_id, buyer, {"stock": 0}, 403, True)
    api.patch("non-admin cannot consume voucher outside checkout", voucher_path, buyer,
              {"currentUsage": 1, "lastOrderId": api.prefix}, 403, True)

    body = order_body(uid, items, code)
    good_id = f"order-{api.prefix}-valid"
    order_path = "Orders/" + good_id
    test_id = f"order-{api.prefix}-bad"
    bad_total = body | {"totalAmount": body["totalAmount"] - 1}
    api.commit("forged total is rejected", buyer, checkout_writes(api, test_id, uid, bad_total, stocks), 403)
    incorrect_stock = stocks | {first_id: stocks[first_id] - 1}
    api.commit("forged stock deduction is rejected", buyer,
               checkout_writes(api, test_id, uid, body, incorrect_stock), 403)
    bad_price = copy.deepcopy(body)
    bad_price["items"][first_id]["price"] = 1
    price_delta = items[first_id]["price"] - 1
    bad_price["subTotal"] -= price_delta
    bad_price["totalAmount"] -= price_delta
    api.commit("forged line price is rejected", buyer, checkout_writes(api, test_id, uid, bad_price, stocks), 403)
    api.commit("missing voucher counter update is rejected", buyer,
               checkout_writes(api, test_id, uid, body, stocks, voucher_uses=None), 403)
    api.commit("forged voucher counter is rejected", buyer,
               checkout_writes(api, test_id, uid, body, stocks, voucher_uses=0), 403)
    bad_discount = body | {"discountAmount": DISCOUNT + 1, "totalAmount": body["totalAmount"] - 1}
    api.commit("forged voucher discount is rejected", buyer,
               checkout_writes(api, test_id, uid, bad_discount, stocks), 403)
    bad_owner = body | {"ownerUid": other_uid}
    api.commit("order ownership cannot be transferred", buyer, checkout_writes(api, test_id, uid, bad_owner, stocks), 403)
    too_many = items | {spare: {"productName": PRODUCT_NAME, "price": 10000, "quantity": 1}}
    api.commit("more than five distinct products is rejected", buyer,
               checkout_writes(api, test_id, uid, order_body(uid, too_many, code), stocks | {spare: 19}), 403)

    api.patch("other shopper sets own cart", cart(other_uid, first_id), other, {"quantity": 3})
    other_line = {first_id: items[first_id] | {"quantity": 3}}
    other_order = order_body(other_uid, other_line, code)
    api.commit("unclaimed voucher cannot be redeemed", other,
               checkout_writes(api, test_id, other_uid, other_order, {first_id: 17}), 403)

    assert field(api.get("failed orders did not touch stock", "Products/" + first_id, buyer), "stock", "integer") == "20"
    assert field(api.get("failed orders did not use voucher", voucher_path, buyer), "currentUsage", "integer") == "0"
    api.get("failed orders retained cart items", cart(uid, first_id), buyer)
    tx = api.begin(buyer)
    missing = api.batch_get("checkout reads missing idempotency key", [order_path], buyer, tx)
    assert missing[0]["missing"].endswith("/" + order_path)
    documents = ["Users/" + uid, voucher_path, claimed(uid, code)]
    documents += [f"Products/{pid}" for pid in items] + [cart(uid, pid) for pid in items]
    readings = api.batch_get("checkout reads profile, voucher, stock and cart", documents, buyer, tx)
    assert len(readings) == len(documents) and all("found" in row for row in readings)
    writes = checkout_writes(api, good_id, uid, body, stocks)
    api.commit("five distinct lines with voucher and cart cleanup", buyer, writes, tx=tx)

    assert field(api.get("owner sees new order", order_path, buyer), "status", "string") == PENDING
    api.get("other account cannot see order", order_path, other, 403)
    api.get("signed-out visitor cannot see order", order_path, expect=403)
    assert includes(api.query("owner lists own orders", buyer, uid), order_path)
    api.query("user cannot list all orders", buyer, expect=403)
    api.query("other account cannot query buyer orders", other, uid, 403)
    assert includes(api.query("admin can list orders", manager), order_path)
    for product_id, stock in stocks.items():
        assert field(api.get("stock was decremented", "Products/" + product_id, buyer), "stock", "integer") == str(stock)
        api.get("checkout removed selected cart row", cart(uid, product_id), buyer, 404)
    api.get("checkout retained unselected cart row", cart(uid, spare), buyer)
    assert field(api.get("voucher consumed once", voucher_path, buyer), "currentUsage", "integer") == "1"
    api.commit("retry cannot re-create an order or consume twice", buyer, writes, (400, 403, 409))

    api.patch("owner cannot advance own order", order_path, buyer, {"status": SHIPPING}, 403, True)
    api.patch("admin cannot skip delivery state", order_path, manager, {"status": DELIVERED}, 403, True)
    shipping_notice = f"Users/{uid}/Notifications/{good_id}:order_shipping"
    delivery_notice = f"Users/{uid}/Notifications/{good_id}:order_delivered"
    for next_status, notice_path, kind in (
        (SHIPPING, shipping_notice, "order_shipping"), (DELIVERED, delivery_notice, "order_delivered"),
    ):
        notice = {"kind": kind, "relatedId": good_id, "subject": good_id, "read": False}
        write_notice = api.write(notice_path, notice, exists=False, server_time="createdAt")
        api.commit("admin cannot create order notice without status update", manager, [write_notice], 403)
        api.commit("admin advances order and notifies owner", manager, [
            api.write(order_path, {"status": next_status}, mask=["status"], exists=True), write_notice,
        ])
        api.get("order owner reads order update", notice_path, buyer)
        api.get("other account cannot see order notice", notice_path, other, 403)
        api.patch("admin cannot alter totals", order_path, manager, {"totalAmount": 0}, 403, True)
    assert field(api.get("owner sees final delivery state", order_path, buyer), "status", "string") == DELIVERED


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", default="demo-petstore")
    parser.add_argument("--firestore-port", type=int, default=8080)
    parser.add_argument("--auth-port", type=int, default=9099)
    args = parser.parse_args()
    api = Emulator(args.project, args.firestore_port, args.auth_port)
    try:
        run(api)
        print(f"Commerce rules integration passed ({api.checked} HTTP checks plus content assertions).")
    finally:
        try:
            api.cleanup()
        except (AssertionError, urllib.error.URLError) as error:
            print(f"Fixture cleanup did not finish: {error}")

