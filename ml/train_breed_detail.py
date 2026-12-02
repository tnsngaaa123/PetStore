"""Train the PetStore photo ranker and compare it with 1.3 on the same holdout."""

import argparse
from collections import Counter
import json
from pathlib import Path
import shutil

import numpy as np

from train_breed_profiles import (
    combined_scores, file_hash, label_index, label_lookup, metrics, ranks, split_features,
)


MIN_REFERENCES = 4
STRONG_DETECTION = .57
SUPPORT_MINIMUM = .53


def read_legacy(assets, catalog):
    settings = catalog["model"]
    size = settings["dimension"]
    count = len(catalog["breeds"])
    values = np.fromfile(assets / "breed_profiles.bin", dtype="<f4")
    end = settings["coarse_rows"] * size
    coarse = values[:end].reshape(-1, size)
    text = values[end:end + count * size].reshape(count, size)
    end += count * size
    references = values[end:end + count * size].reshape(count, size)
    offsets = values[-2 * count:-count]
    bias = values[-count:]
    counts = np.array([row["reference_photos"] for row in catalog["breeds"]])
    species = np.array([0 if row["species"] == "dog" else 1 for row in catalog["breeds"]])
    return settings, coarse, text, references, offsets, bias, counts, species


def archive_features(path):
    with np.load(path, allow_pickle=False) as array:
        return {name: array[name] for name in array.files}


def load_splits(args, breeds):
    reference_paths = [args.broad / (name + "-embeddings.npz") for name in ("dog", "cat", "oxford", "wiki")]
    splits, _, _ = split_features(reference_paths, breeds, include_digest=True)
    base = archive_features(args.detail / "base.npz")
    detail_by_id = {digest: index for index, digest in enumerate(base["digests"])}
    datasets = {}
    for split, rows in splits.items():
        sources, targets, clips, keys = zip(*rows)
        order = [detail_by_id[digest] for digest in keys]
        datasets[split] = {
            name: base[name][order] for name in ("details", "patches", "detected", "confidence")
        } | {"clip": np.stack(clips), "targets": np.array(targets), "sources": np.array(sources)}
    assert len(datasets["test"]["targets"]) == 1410
    assert len(datasets["validation"]["targets"]) == 770

    extra_files = ([args.detail / "oxford-extra.npz"] if args.with_extra else []) + args.extra
    if extra_files:
        lookup = label_lookup(breeds)
        seen = set(detail_by_id)
        fingerprints = []
        for path in reference_paths:
            with np.load(path, allow_pickle=False) as archive:
                fingerprints.extend(int(value, 16) for value in archive["signatures"])
        known = np.array(fingerprints, dtype=np.uint64)
        for file in extra_files:
            extra = archive_features(file)
            extra_signatures, keep, targets = [], [], []
            for index, (source, label, digest, signature) in enumerate(zip(
                extra["sources"], extra["labels"], extra["digests"], extra["signatures"],
            )):
                source_name = {"oxford-train-extra": "oxford-train", "cat-archive-extra": "cat-archive"}.get(source, source)
                target = label_index(source_name, label, lookup)
                fingerprint = np.uint64(int(signature, 16))
                if target is None or digest in seen:
                    continue
                if np.any(np.bitwise_count(known ^ fingerprint) <= 3) or any(
                    (int(fingerprint) ^ prior).bit_count() <= 3 for prior in extra_signatures
                ):
                    continue
                extra_signatures.append(int(fingerprint))
                keep.append(index)
                targets.append(target)
                seen.add(digest)
            known = np.concatenate([known, np.array(extra_signatures, dtype=np.uint64)])
            extra_set = {name: extra[name][keep] for name in ("details", "patches", "detected", "confidence", "sources")}
            extra_set |= {"targets": np.array(targets, dtype=np.int64), "clip": extra["vectors"][keep]}
            train = datasets["train"]
            datasets["train"] = {key: np.concatenate([train[key], extra_set[key]]) for key in train}
            print(f"Added {len(keep)} deduplicated photos from {file.name}.", flush=True)
    return datasets, base


def make_features(dataset, weights):
    return np.ascontiguousarray(np.concatenate([
        dataset["details"] * weights[0], dataset["patches"] * weights[1], dataset["clip"] * weights[2],
    ], axis=1), dtype=np.float32)


def quantize(train, target, count):
    order = np.argsort(target, kind="stable")
    bank = train[order]
    scales = np.maximum(np.abs(bank).max(axis=1) / 127, 1e-8)
    rows = np.clip(np.rint(bank / scales[:, None]), -127, 127).astype(np.int8)
    return rows, scales, np.bincount(target, minlength=count)


def nearest(samples, scales, sizes, inputs):
    train = samples.astype(np.float32) * scales[:, None]
    similarity = inputs @ train.T
    scores = np.zeros((len(inputs), len(sizes)), np.float32)
    start = 0
    for index, size in enumerate(sizes):
        if size:
            group = similarity[:, start:start + size]
            count = min(3, size)
            close = np.partition(group, size - count, axis=1)[:, -count:]
            scores[:, index] = .45 * close.max(axis=1) + .55 * close.mean(axis=1)
        start += size
    return scores


def train_ridge(inputs, targets, sizes, species, regularization):
    count, dimensions = len(sizes), inputs.shape[1]
    coefficients = np.zeros((count, dimensions), np.float32)
    bias = np.zeros(count, np.float32)
    for kind in (0, 1):
        classes = np.flatnonzero((species == kind) & (sizes >= MIN_REFERENCES))
        select = np.isin(targets, classes)
        x = inputs[select]
        y = (targets[select, None] == classes).astype(np.float32)
        weights = np.power(sizes[targets[select]], -.38)
        weights /= weights.mean()
        mean = np.average(x, weights=weights, axis=0).astype(np.float32)
        center = x - mean
        weighted = (center * weights[:, None]).T
        covariance = weighted @ center
        covariance.flat[::dimensions + 1] += regularization
        fit = np.linalg.solve(covariance, weighted @ y)
        coefficients[classes] = fit.T
        bias[classes] = np.average(y, weights=weights, axis=0) - mean @ fit
    return coefficients, bias


def legacy_scores(dataset, legacy, use_detector):
    settings, coarse, text, references, offsets, bias, counts, species = legacy
    clips = dataset["clip"]
    coarse_scores = clips @ coarse.T
    predicted = coarse_scores[:, :2].argmax(axis=1)
    accepted = coarse_scores[:, :2].max(axis=1) - coarse_scores[:, 2:].max(axis=1) >= settings["pet_margin"]
    if use_detector:
        detected = dataset["detected"]
        confidence = dataset["confidence"]
        override = (detected >= 0) & ((confidence >= STRONG_DETECTION) | ~accepted)
        predicted[override] = detected[override]
        accepted |= override
    text_scores = clips @ text.T - offsets
    text_scores[predicted[:, None] != species[None, :]] = -np.inf
    reference = clips @ references.T + bias
    return text_scores, combined_scores(text_scores, reference, counts,
                                       settings["reference_weight"], settings["reference_floor"]), accepted


def scores(legacy, knn, linear, sizes, params):
    legacy_weight, neighbor_weight, neighbor_floor, linear_weight = params
    floor = np.where(sizes >= MIN_REFERENCES, neighbor_floor, max(.71, neighbor_floor))
    visual = np.maximum(0, knn - floor) * (sizes > 0)
    return legacy_weight * legacy + neighbor_weight * visual + linear_weight * np.maximum(0, linear)


def ordering(values, text, sizes):
    ranked = np.argsort(-values, axis=1, kind="stable")[:, :5]
    named = text.argmax(axis=1)
    use_name = (sizes[named] < MIN_REFERENCES) & ~(ranked == named[:, None]).any(axis=1)
    ranked[use_name, -1] = named[use_name]
    return ranked


def measures(ranking, accepted, data):
    truth, sources = data["targets"], data["sources"]
    result = {"overall": metrics(ranking, truth, accepted)}
    for source in sorted(set(sources)):
        group = sources == source
        result[source] = metrics(ranking[group], truth[group], accepted[group])
    return result


def objective(order, accepted, data):
    truth = data["targets"]
    top1 = accepted & (order[:, 0] == truth)
    top3 = accepted & (order[:, :3] == truth[:, None]).any(axis=1)
    src = data["sources"]
    source_average = np.mean([top1[src == name].mean() for name in set(src)])
    return .57 * top1.mean() + .28 * source_average + .15 * top3.mean()


def search(datasets, legacy):
    train, validation = datasets["train"], datasets["validation"]
    species = legacy[-1]
    text, clip_scores, accepted = legacy_scores(validation, legacy, True)
    baseline_text, baseline, baseline_accept = legacy_scores(validation, legacy, False)
    print("Baseline validation:", metrics(ranks(baseline, baseline_text), validation["targets"], baseline_accept), flush=True)
    best = (-1, None)
    for proportions in ((.75, .15, .10), (.62, .08, .30), (.85, .00, .15)):
        weights = np.sqrt(np.asarray(proportions, dtype=np.float32))
        train_features = make_features(train, weights)
        validation_features = make_features(validation, weights)
        bank, scales, sizes = quantize(train_features, train["targets"], len(species))
        local = nearest(bank, scales, sizes, validation_features)
        for regularization in (.6, 2.2):
            head, bias = train_ridge(train_features, train["targets"], sizes, species, regularization)
            linear = validation_features @ head.T + bias
            for legacy_weight in (.45, .70, 1.0):
                for neighbor_weight in (.6, 1.1, 1.65):
                    for neighbor_floor in (.48, .57, .66):
                        for linear_weight in (.18, .40, .68):
                            params = (legacy_weight, neighbor_weight, neighbor_floor, linear_weight)
                            values = scores(clip_scores, local, linear, sizes, params)
                            rank = ordering(values, text, sizes)
                            grade = objective(rank, accepted, validation)
                            if grade > best[0]:
                                model = weights, bank, scales, sizes, head, bias, params
                                best = grade, (model, values, rank, local)
        print(f"Calibration through {proportions}: {best[0]:.4f}", flush=True)

    model, values, rank, local = best[1]
    sizes = model[3]
    row = np.arange(len(values))
    first, second = rank[:, 0], rank[:, 1]
    margin = values[row, first] - values[row, second]
    correct = first == validation["targets"]
    eligible = accepted & (sizes[first] >= MIN_REFERENCES) & (local[row, first] >= SUPPORT_MINIMUM)
    thresholds = []
    predicted_species = species[first]
    for kind in (0, 1):
        threshold = 1.0
        for candidate in (.02, .035, .05, .075, .10, .14, .18, .24, .32, .45):
            high = eligible & (predicted_species == kind) & (margin >= candidate)
            if high.sum() >= 12 and correct[high].mean() >= .93:
                threshold = candidate
                break
        thresholds.append(threshold)
    return model, thresholds, metrics(rank, validation["targets"], accepted)


def evaluate(datasets, model, legacy, cut):
    weights, bank, scales, sizes, head, bias, params = model
    test = datasets["test"]
    inputs = make_features(test, weights)
    text, clip_scores, accepted = legacy_scores(test, legacy, True)
    old_text, old_scores, old_accept = legacy_scores(test, legacy, False)
    local = nearest(bank, scales, sizes, inputs)
    linear = inputs @ head.T + bias
    values = scores(clip_scores, local, linear, sizes, params)
    ranking = ordering(values, text, sizes)
    row = np.arange(len(values))
    first, second = ranking[:, 0], ranking[:, 1]
    correct = first == test["targets"]
    high = (accepted & (sizes[first] >= MIN_REFERENCES) & (local[row, first] >= SUPPORT_MINIMUM)
            & (values[row, first] - values[row, second] >= np.asarray(cut)[legacy[-1][first]]))
    confidence = {
        "photos": int(high.sum()),
        "top1_accuracy": float(correct[high].mean()) if high.any() else None,
    }
    for kind, species_name in ((0, "dog"), (1, "cat")):
        group = high & (legacy[-1][test["targets"]] == kind)
        confidence[species_name] = {"photos": int(group.sum()),
                                    "top1_accuracy": float(correct[group].mean()) if group.any() else None}
    old_report = measures(ranks(old_scores, old_text), old_accept, test)
    new_report = measures(ranking, accepted, test)
    for kind, species_name in ((0, "dog"), (1, "cat")):
        group = legacy[-1][test["targets"]] == kind
        old_report[species_name] = metrics(ranks(old_scores[group], old_text[group]),
                                           test["targets"][group], old_accept[group])
        new_report[species_name] = metrics(ranking[group], test["targets"][group], accepted[group])
    return old_report, new_report, confidence


def export(args, model, cut, output):
    weights, bank, scales, sizes, head, bias, params = model
    output.mkdir(parents=True, exist_ok=True)
    local = output / "breed_detail.bin"
    with local.open("wb") as stream:
        head.astype("<f4").tofile(stream)
        bias.astype("<f4").tofile(stream)
        scales.astype("<f4").tofile(stream)
        bank.tofile(stream)
    models = {
        "dinov2-small-int8.onnx": "breed_detail_encoder.onnx",
        "yolox_nano.onnx": "breed_pet_detector.onnx",
        "DINOv2-LICENSE.txt": "DINOv2-LICENSE.txt",
        "YOLOX-LICENSE.txt": "YOLOX-LICENSE.txt",
    }
    for original, asset in models.items():
        shutil.copyfile(args.detail / original, output / asset)
    values = {
        "version": 1, "dimensions": int(head.shape[1]), "weights": weights.tolist(),
        "samples_per_breed": sizes.tolist(),
        "legacy_weight": params[0], "neighbor_weight": params[1], "neighbor_floor": params[2],
        "linear_weight": params[3], "confidence_margin": cut, "confidence_support": SUPPORT_MINIMUM,
        "strong_detection": STRONG_DETECTION,
        "profiles_sha256": file_hash(local),
        "detail_sha256": file_hash(output / "breed_detail_encoder.onnx"),
        "detector_sha256": file_hash(output / "breed_pet_detector.onnx"),
    }
    (output / "breed_detail.json").write_text(json.dumps(values, indent=2) + "\n", encoding="utf-8")
    return values


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", required=True, type=Path)
    parser.add_argument("--broad", required=True, type=Path)
    parser.add_argument("--detail", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--with-extra", action="store_true")
    parser.add_argument("--extra", type=Path, action="append", default=[])
    args = parser.parse_args()
    catalog = json.loads((args.assets / "breed_catalog.json").read_text(encoding="utf-8"))
    datasets, base = load_splits(args, catalog["breeds"])
    legacy = read_legacy(args.assets, catalog)
    model, cut, validation = search(datasets, legacy)
    old, improved, confidence = evaluate(datasets, model, legacy, cut)
    exported = export(args, model, cut, args.out)
    negatives = base["sources"] == "nonpet-smoke"
    report = {
        "catalog": dict(Counter(row["species"] for row in catalog["breeds"])),
        "trained_breeds": int((model[3] >= MIN_REFERENCES).sum()),
        "breeds_with_reference": int((model[3] > 0).sum()),
        "splits": {name: len(data["targets"]) for name, data in datasets.items()},
        "training_sources": dict(Counter(datasets["train"]["sources"])),
        "validation": validation, "baseline_1_3": old, "test": improved,
        "high_confidence": confidence,
        "detector_nonpet_smoke": {"photos": int(negatives.sum()),
                                  "rejected": int((base["detected"][negatives] < 0).sum())},
        "assets": {key: value for key, value in exported.items() if key.endswith("_sha256")},
    }
    (args.out / "metrics-v14.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2), flush=True)


if __name__ == "__main__":
    main()
