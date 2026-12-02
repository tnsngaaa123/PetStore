"""Generate the exact Firestore allowlist for the app's built-in catalog."""

import argparse
import json
from pathlib import Path
import re


ROOT = Path(__file__).resolve().parents[1]
START = "    // BEGIN STARTER CATALOG"
END = "    // END STARTER CATALOG"


def quoted(value):
    return json.dumps(value, ensure_ascii=False)


def generate(items):
    lines = [
        START,
        "    function starterData(name, description, category, price, stock, photo) {",
        "      return {'name': name, 'description': description, 'category': category,",
        "          'price': price, 'stock': stock, 'active': true,",
        "          'imageUrl': 'file:///android_asset/starter_catalog/' + photo};",
        "    }",
        "",
        "    function starterProduct(productId) {",
        "      return {",
    ]
    for index, item in enumerate(items):
        fields = ("name", "description", "category", "price", "stock", "photo")
        args = ", ".join(quoted(item[field]) for field in fields)
        comma = "," if index < len(items) - 1 else ""
        lines.append(f"        {quoted(item['id'])}: starterData({args}){comma}")
    lines += ["      }.get(productId, null);", "    }", END]
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    asset = ROOT / "app/src/main/assets/starter_catalog/catalog.json"
    items = json.loads(asset.read_text(encoding="utf-8"))
    assert len(items) == len({item["id"] for item in items}) == 20
    for item in items:
        assert re.fullmatch(r"petstore-[a-z0-9-]+", item["id"])
        assert re.fullmatch(r"[a-z0-9_-]+\.jpg", item["photo"])
        assert (asset.parent / item["photo"]).is_file()
    rules = ROOT / "firestore.rules"
    existing = rules.read_text(encoding="utf-8")
    block = generate(items)
    updated, matches = re.subn(re.escape(START) + r".*?" + re.escape(END), lambda _: block,
                              existing, flags=re.S)
    if matches != 1:
        raise ValueError("Expected one generated starter catalog block")
    if args.check:
        assert updated == existing, "Starter catalog and Firestore rules differ"
    else:
        rules.write_text(updated, encoding="utf-8")
    print(f"Verified {len(items)} starter product rules.")


if __name__ == "__main__":
    main()
