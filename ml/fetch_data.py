"""Download the Oxford-IIIT Pet train/test files from the Hugging Face Viewer API."""

import argparse
import hashlib
import json
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request, urlopen

DATASET = "timm/oxford-iiit-pet"
API = "https://datasets-server.huggingface.co/parquet?" + urlencode({"dataset": DATASET})
SPLITS = ("train", "test")


def request(url):
    return urlopen(Request(url, headers={"User-Agent": "PetStore2-dataset/1.0"}), timeout=120)


def download(file, directory, index):
    target = directory / f"{file['split']}-{index:03}.parquet"
    temporary = target.with_suffix(".part")
    digest = hashlib.sha256()
    total = 0
    print(f"Downloading {target.name} ({file['size']:,} bytes)", flush=True)
    with request(file["url"]) as response, temporary.open("wb") as output:
        while chunk := response.read(1024 * 1024):
            digest.update(chunk)
            total += len(chunk)
            output.write(chunk)
    if total != file["size"]:
        raise RuntimeError(f"Unexpected size for {target.name}: {total}")
    temporary.replace(target)
    return {
        "split": file["split"], "file": target.name, "url": file["url"],
        "size": total, "sha256": digest.hexdigest(),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", type=Path, required=True)
    args = parser.parse_args()
    args.data.mkdir(parents=True, exist_ok=True)
    with request(API) as response:
        files = json.load(response)["parquet_files"]
    manifest = {"dataset": DATASET, "api": API, "files": []}
    for split in SPLITS:
        subset = sorted((file for file in files if file["config"] == "default"
                         and file["split"] == split), key=lambda file: file["filename"])
        if not subset:
            raise RuntimeError(f"API did not return the {split} split")
        for index, file in enumerate(subset):
            manifest["files"].append(download(file, args.data, index))
    (args.data / "dataset.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
