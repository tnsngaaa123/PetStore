"""Train the PetStore2 breed classifier and verify the exported LiteRT model."""

import argparse
import hashlib
from io import BytesIO
import json
import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps
import pyarrow.parquet as pq

from fetch_dog_api import BREEDS as DOG_API_BREEDS


CLASSES = {
    "abyssinian": "Mèo Abyssinian",
    "american_bulldog": "Chó Bulldog Mỹ",
    "american_pit_bull_terrier": "Chó Pit Bull Terrier Mỹ",
    "basset_hound": "Chó Basset Hound",
    "beagle": "Chó Beagle",
    "bengal": "Mèo Bengal",
    "birman": "Mèo Birman",
    "bombay": "Mèo Bombay",
    "boxer": "Chó Boxer",
    "british_shorthair": "Mèo Anh lông ngắn",
    "chihuahua": "Chó Chihuahua",
    "egyptian_mau": "Mèo Mau Ai Cập",
    "english_cocker_spaniel": "Chó Cocker Spaniel Anh",
    "english_setter": "Chó Setter Anh",
    "german_shorthaired": "Chó German Shorthaired Pointer",
    "great_pyrenees": "Chó núi Pyrenees",
    "havanese": "Chó Havanese",
    "japanese_chin": "Chó Chin Nhật Bản",
    "keeshond": "Chó Keeshond",
    "leonberger": "Chó Leonberger",
    "maine_coon": "Mèo Maine Coon",
    "miniature_pinscher": "Chó Phốc hươu",
    "newfoundland": "Chó Newfoundland",
    "persian": "Mèo Ba Tư",
    "pomeranian": "Chó Phốc sóc",
    "pug": "Chó Pug",
    "ragdoll": "Mèo Ragdoll",
    "russian_blue": "Mèo Nga xanh",
    "saint_bernard": "Chó Saint Bernard",
    "samoyed": "Chó Samoyed",
    "scottish_terrier": "Chó Scottish Terrier",
    "shiba_inu": "Chó Shiba Inu",
    "siamese": "Mèo Xiêm",
    "sphynx": "Mèo Sphynx",
    "staffordshire_bull_terrier": "Chó Staffordshire Bull Terrier",
    "wheaten_terrier": "Chó Wheaten Terrier",
    "yorkshire_terrier": "Chó Yorkshire Terrier",
}
CLASS_INDEX = {name: index for index, name in enumerate(CLASSES)}
IMAGE_SIZE = 160
SEED = 1691
BATCH = 32


def label_names(parquet):
    metadata = json.loads(parquet.schema_arrow.metadata[b"huggingface"])
    return metadata["info"]["features"]["label"]["names"]


def decode(image_bytes):
    with Image.open(BytesIO(image_bytes)) as image:
        rgb = ImageOps.exif_transpose(image).convert("RGB")
        return np.asarray(rgb.resize((IMAGE_SIZE, IMAGE_SIZE), Image.Resampling.BILINEAR))


def load_split(paths, seen):
    images, targets = [], []
    for path in paths:
        parquet = pq.ParquetFile(path)
        names = label_names(parquet)
        for batch in parquet.iter_batches(batch_size=48, columns=["image", "label"]):
            for row in batch.to_pylist():
                image_bytes = row["image"]["bytes"]
                digest = hashlib.sha256(image_bytes).digest()
                if digest in seen:
                    continue
                seen.add(digest)
                name = names[row["label"]]
                images.append(decode(image_bytes))
                targets.append(CLASS_INDEX[name])
    if set(targets) != set(range(len(CLASSES))):
        raise ValueError("Dataset split lacks a required class")
    return np.stack(images), np.asarray(targets, dtype=np.int32)


def load_dog_split(data, manifest, split, seen, class_index):
    images, targets = [], []
    for record in manifest["images"]:
        if record["split"] != split:
            continue
        content = (data / record["file"]).read_bytes()
        digest = hashlib.sha256(content)
        if digest.hexdigest() != record["sha256"]:
            raise ValueError(f"Image checksum mismatch: {record['file']}")
        if digest.digest() in seen:
            continue
        seen.add(digest.digest())
        images.append(decode(content))
        targets.append(class_index[record["breed"]])
    if set(targets) != {class_index[name] for name in DOG_API_BREEDS}:
        raise ValueError(f"Dog API {split} split lacks a required breed")
    return np.stack(images), np.asarray(targets, dtype=np.int32)


def validation_split(groups, rng):
    train_ids, validation_ids = [], []
    for name in np.unique(groups):
        indices = rng.permutation(np.flatnonzero(groups == name))
        count = max(1, round(len(indices) * 0.2))
        validation_ids.extend(indices[:count])
        train_ids.extend(indices[count:])
    return rng.permutation(train_ids), rng.permutation(validation_ids)


def train(tf, images, targets, train_ids, validation_ids, fine_tune_epochs, class_count):
    keras = tf.keras
    base = keras.applications.MobileNetV3Small(
        input_shape=(IMAGE_SIZE, IMAGE_SIZE, 3), include_top=False,
        weights="imagenet", pooling="avg", include_preprocessing=True,
    )
    base.trainable = False
    # Cache frozen backbone features for the original and mirrored training images.
    train_images = images[train_ids]
    validation_images = images[validation_ids]
    features = base.predict(train_images, batch_size=BATCH, verbose=0)
    flipped = base.predict(train_images[:, :, ::-1, :], batch_size=BATCH, verbose=0)
    validation_features = base.predict(validation_images, batch_size=BATCH, verbose=0)

    head = keras.Sequential([
        keras.Input(shape=(base.output_shape[-1],)),
        keras.layers.Dropout(0.25),
        keras.layers.Dense(class_count, activation="softmax"),
    ], name="breed_probabilities")
    head.compile(optimizer=keras.optimizers.Adam(0.003),
                 loss="sparse_categorical_crossentropy", metrics=["accuracy"])
    head.fit(np.concatenate([features, flipped]), np.tile(targets[train_ids], 2),
             validation_data=(validation_features, targets[validation_ids]),
             batch_size=BATCH, epochs=20, verbose=2,
             callbacks=[keras.callbacks.EarlyStopping(patience=4, restore_best_weights=True)])

    inputs = keras.Input(shape=(IMAGE_SIZE, IMAGE_SIZE, 3), name="rgb")
    outputs = head(base(inputs, training=False))
    model = keras.Model(inputs, outputs)
    if not fine_tune_epochs:
        return model

    frozen_weights = model.get_weights()
    model.compile(loss="sparse_categorical_crossentropy", metrics=["accuracy"])
    baseline = model.evaluate(validation_images, targets[validation_ids], batch_size=BATCH, verbose=0)[0]
    base.trainable = True
    for layer in base.layers[:-20]:
        layer.trainable = False
    for layer in base.layers[-20:]:
        if isinstance(layer, keras.layers.BatchNormalization):
            layer.trainable = False
    model.compile(optimizer=keras.optimizers.Adam(0.00005),
                  loss="sparse_categorical_crossentropy", metrics=["accuracy"])
    model.fit(train_images, targets[train_ids], batch_size=BATCH, epochs=fine_tune_epochs,
              validation_data=(validation_images, targets[validation_ids]), verbose=2,
              callbacks=[keras.callbacks.EarlyStopping(patience=2, restore_best_weights=True)])
    tuned = model.evaluate(validation_images, targets[validation_ids], batch_size=BATCH, verbose=0)[0]
    if tuned >= baseline:
        model.set_weights(frozen_weights)
        print("Fine-tuning did not improve validation loss. Using the frozen backbone model.", flush=True)
    return model


def predict_litert(tf, model, images, class_count):
    interpreter = tf.lite.Interpreter(model_content=model, num_threads=2)
    interpreter.allocate_tensors()
    input_tensor = interpreter.get_input_details()[0]
    output_tensor = interpreter.get_output_details()[0]
    if list(input_tensor["shape"]) != [1, IMAGE_SIZE, IMAGE_SIZE, 3]:
        raise ValueError("Unexpected model input shape")
    if list(output_tensor["shape"]) != [1, class_count]:
        raise ValueError("Unexpected model output shape")
    if input_tensor["dtype"] != np.float32 or output_tensor["dtype"] != np.float32:
        raise ValueError("Model input and output must both be float32")
    predictions = []
    for image in images:
        interpreter.set_tensor(input_tensor["index"], image[np.newaxis].astype(np.float32))
        interpreter.invoke()
        predictions.append(interpreter.get_tensor(output_tensor["index"])[0])
    scores = np.stack(predictions)
    if not np.isfinite(scores).all() or not np.allclose(scores.sum(axis=1), 1, atol=0.002):
        raise ValueError("Exported model returned invalid probabilities")
    return scores


def choose_threshold(scores, targets):
    confidence = scores.max(axis=1)
    correct = scores.argmax(axis=1) == targets
    for threshold in (0.50, 0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90):
        above = confidence >= threshold
        if above.any() and correct[above].mean() >= 0.90:
            return threshold
    return 0.90


def summarize(scores, targets, threshold, class_index):
    predictions = np.argmax(scores, axis=1)
    candidates = np.argsort(-scores, axis=1)[:, :3]
    confident = scores.max(axis=1) >= threshold
    per_breed = {}
    for name, index in class_index.items():
        selected = targets == index
        if selected.any():
            per_breed[name] = {"examples": int(selected.sum()),
                               "top1_accuracy": float((predictions[selected] == index).mean())}
    return {
        "examples": len(targets),
        "top1_accuracy": float((predictions == targets).mean()),
        "top3_accuracy": float((candidates == targets[:, None]).any(axis=1).mean()),
        "high_confidence_coverage": float(confident.mean()),
        "high_confidence_top1_accuracy": (
            float((predictions[confident] == targets[confident]).mean()) if confident.any() else None
        ),
        "per_breed": per_breed,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data", type=Path, required=True)
    parser.add_argument("--dog-data", type=Path)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--metrics", type=Path, required=True)
    parser.add_argument("--fine-tune-epochs", type=int, default=5)
    args = parser.parse_args()
    os.environ.setdefault("KERAS_HOME", str(args.data.resolve() / "keras"))
    os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
    import tensorflow as tf

    tf.keras.utils.set_random_seed(SEED)
    manifest = json.loads((args.data / "dataset.json").read_text(encoding="utf-8"))
    for file in manifest["files"]:
        with (args.data / file["file"]).open("rb") as dataset_file:
            if hashlib.file_digest(dataset_file, "sha256").hexdigest() != file["sha256"]:
                raise ValueError(f"Dataset checksum mismatch: {file['file']}")
    train_files = [args.data / file["file"] for file in manifest["files"] if file["split"] == "train"]
    test_files = [args.data / file["file"] for file in manifest["files"] if file["split"] == "test"]
    rng = np.random.default_rng(SEED)
    seen = set()
    labels = dict(CLASSES)
    images, targets = load_split(train_files, seen)
    if args.dog_data:
        dog_manifest_bytes = (args.dog_data / "dog-api.json").read_bytes()
        dog_manifest = json.loads(dog_manifest_bytes)
        labels.update({name: details[0] for name, details in DOG_API_BREEDS.items()})
        class_index = {name: index for index, name in enumerate(labels)}
        dog_images, dog_targets = load_dog_split(args.dog_data, dog_manifest, "train", seen, class_index)
        images = np.concatenate((images, dog_images))
        targets = np.concatenate((targets, dog_targets))
        del dog_images
    else:
        class_index = CLASS_INDEX
    class_count = len(labels)
    train_ids, validation_ids = validation_split(targets, rng)
    print(f"Training {len(train_ids)} images, validating {len(validation_ids)} images", flush=True)
    model = train(tf, images, targets, train_ids, validation_ids, args.fine_tune_epochs, class_count)

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.target_spec.supported_types = [tf.float16]
    model_bytes = converter.convert()
    validation_scores = predict_litert(tf, model_bytes, images[validation_ids], class_count)
    threshold = choose_threshold(validation_scores, targets[validation_ids])
    test_images, test_targets = load_split(test_files, seen)
    print(f"Testing {len(test_targets)} images using the exported model", flush=True)
    test_scores = predict_litert(tf, model_bytes, test_images, class_count)
    metrics = {
        "dataset": manifest, "seed": SEED, "tensorflow": tf.__version__,
        "train_examples": len(train_ids), "validation_examples": len(validation_ids),
        "fine_tune_epochs_requested": args.fine_tune_epochs, "threshold": threshold,
        "model_bytes": len(model_bytes), "model_sha256": hashlib.sha256(model_bytes).hexdigest(),
        "test": summarize(test_scores, test_targets, threshold, class_index),
    }
    if args.dog_data:
        dog_images, dog_targets = load_dog_split(args.dog_data, dog_manifest, "test", seen, class_index)
        dog_scores = predict_litert(tf, model_bytes, dog_images, class_count)
        metrics["dog_api"] = {
            "endpoint": dog_manifest["api"],
            "manifest_sha256": hashlib.sha256(dog_manifest_bytes).hexdigest(),
            "test": summarize(dog_scores, dog_targets, threshold, class_index),
        }
    config = {
        "image_size": IMAGE_SIZE, "labels": list(labels.values()), "threshold": threshold,
    }
    args.assets.mkdir(parents=True, exist_ok=True)
    (args.assets / "pet_breeds.tflite").write_bytes(model_bytes)
    (args.assets / "pet_breeds.json").write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n",
                                               encoding="utf-8")
    args.metrics.write_text(json.dumps(metrics, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(metrics["test"], indent=2), flush=True)


if __name__ == "__main__":
    main()
