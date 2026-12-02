"""Verify the starter catalog and care inbox against local Firebase emulators."""

import argparse
import json
from pathlib import Path

from care import CARING, COMPLETED, fixture
from commerce import Emulator, field


def catalog():
    here = Path(__file__).resolve().parent
    asset = here / "catalog.json"
    if not asset.is_file():
        asset = here.parent / "app/src/main/assets/starter_catalog/catalog.json"
    products = {}
    for item in json.loads(asset.read_text(encoding="utf-8")):
        products["Products/" + item["id"]] = {
            key: item[key] for key in ("name", "description", "category", "price", "stock")
        } | {"active": True, "imageUrl": "file:///android_asset/starter_catalog/" + item["photo"]}
    assert len(products) == 20
    return products


def verify_catalog(api, buyer, manager):
    products = catalog()
    paths = list(products)
    first = paths[0]
    item = products[first]
    api.patch("signed-out user cannot bootstrap catalog", first, None, item, 403)
    api.patch("user cannot spoof a starter price", first, buyer, item | {"price": 1}, 403)
    api.patch("user cannot spoof a starter photo", first, buyer, item | {"imageUrl": ""}, 403)
    api.patch("user cannot add a new starter ID", "Products/petstore-not-listed", buyer, item, 403)
    transaction = api.begin(buyer)
    missing = api.batch_get("first shopper reads catalog before seeding", paths, buyer, transaction)
    assert len(missing) == len(paths) and all("missing" in row for row in missing)
    api.commit("first shopper creates all 20 catalog entries", buyer,
               [api.write(path, data, exists=False) for path, data in products.items()], tx=transaction)
    documents = api.list("first shopper sees all 20 products", "Products", buyer)["documents"]
    assert len(documents) == len(paths)
    assert {row["name"] for row in documents} == {api.doc_prefix + "/" + path for path in paths}
    api.patch("admin changes existing starter stock", first, manager, {"stock": 29}, masked=True)
    api.patch("shopper cannot reset modified stock by reseeding", first, buyer, item, 403)
    assert field(api.get("admin stock is preserved", first, buyer), "stock", "integer") == "29"


def verify_care_notices(api, uid, buyer, other_uid, other, manager):
    record_id = "care-" + api.prefix
    record = "pet_records/" + record_id
    subject = "Milo"

    def notice(kind, *, recipient=None, pickup=None, name=subject):
        event = f"{record_id}:{kind}" + (f":{pickup}" if pickup else "")
        collection = f"Users/{recipient}/Notifications" if recipient else "AdminNotifications"
        path = collection + "/" + event
        fields = {"kind": kind, "relatedId": record_id, "subject": name, "read": False}
        return path, api.write(path, fields, exists=False, server_time="createdAt")

    inbox_record, created = notice("care_created")
    api.commit("care notice requires record creation", buyer, [created], 403)
    api.commit("record and admin notice created together", buyer, [
        api.write(record, fixture(uid), exists=False), created,
    ])
    api.get("only admins can see new care notice", inbox_record, manager)
    api.get("owner cannot open admin inbox", inbox_record, buyer, 403)

    accepted_path, accepted = notice("care_accepted", recipient=uid)
    accept = api.write(record, {"status": CARING}, exists=True, mask=["status"])
    _, wrong_recipient = notice("care_accepted", recipient=other_uid)
    api.commit("admin cannot notify a different customer about care", manager, [accept, wrong_recipient], 403)
    api.commit("admin accepts care and notifies its owner", manager, [accept, accepted])
    api.get("owner can read acceptance notice", accepted_path, buyer)
    api.get("other customer cannot see acceptance notice", accepted_path, other, 403)
    api.patch("owner marks their own notice read", accepted_path, buyer, {"read": True}, masked=True)
    api.patch("owner cannot rewrite notification content", accepted_path, buyer,
              {"subject": "Other pet"}, 403, masked=True)

    for sequence, outcome in (("first", "declined"), ("second", "approved")):
        pickup = api.prefix + "-" + sequence
        queue_path, queued = notice("pickup_requested", pickup=pickup)
        state = {"earlyPickupState": "requested", "earlyPickupRequestId": pickup}
        request = api.write(record, state, exists=True, mask=list(state))
        _, wrong_subject = notice("pickup_requested", pickup=pickup, name="Other pet")
        api.commit("pickup notification must match pet", buyer, [request, wrong_subject], 403)
        api.commit("owner submits request to the admin queue", buyer, [request, queued])
        assert field(api.get("requested pickup remains caring", record, buyer), "status", "string") == CARING
        api.get("admin receives pickup request", queue_path, manager)
        api.patch("only admin can mark admin notice read", queue_path, buyer, {"read": True}, 403, masked=True)
        api.patch("admin marks pickup notice read", queue_path, manager, {"read": True}, masked=True)
        target = COMPLETED if outcome == "approved" else CARING
        status = {"earlyPickupState": outcome, "status": target}
        review = api.write(record, status, exists=True, mask=list(status))
        recipient_path, response = notice("pickup_" + outcome, recipient=uid, pickup=pickup)
        api.commit("user cannot review their request", buyer, [review, response], 403)
        api.commit("admin reviews request and notifies owner", manager, [review, response])
        assert field(api.get("owner receives pickup outcome", record, buyer), "status", "string") == target
        api.get("owner can read pickup outcome notification", recipient_path, buyer)
        api.get("other customer cannot read pickup outcome", recipient_path, other, 403)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", default="demo-petstore")
    parser.add_argument("--firestore-port", type=int, default=8080)
    parser.add_argument("--auth-port", type=int, default=9099)
    args = parser.parse_args()
    api = Emulator(args.project, args.firestore_port, args.auth_port)
    try:
        uid, buyer = api.signup("starter-buyer")
        other_uid, other = api.signup("other-buyer")
        _, manager = api.signup("care-reviewer", "admin")
        verify_catalog(api, buyer, manager)
        verify_care_notices(api, uid, buyer, other_uid, other, manager)
        print(f"PetStore 1.3 integration passed ({api.checked} HTTP checks plus content assertions).")
    finally:
        api.cleanup()
