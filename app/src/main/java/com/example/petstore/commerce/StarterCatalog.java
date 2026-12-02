package com.example.petstore.commerce;

import android.content.res.AssetManager;
import android.util.Log;

import com.example.petstore.room.Product;
import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestoreException;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class StarterCatalog {

    private static final String ASSET_FOLDER = "starter_catalog/";
    private static Map<String, JSONObject> items;
    private static Task<Integer> synchronization;

    private StarterCatalog() {}

    public static synchronized Task<Integer> ensurePresent(AssetManager assets) {
        if (synchronization != null
                && (!synchronization.isComplete() || synchronization.isSuccessful())) {
            return synchronization;
        }
        CollectionReference products = Commerce.db().collection("Products");
        synchronization =
                Commerce.db()
                        .runTransaction(
                                transaction -> {
                                    try {
                                        Map<DocumentReference, JSONObject> missing =
                                                new LinkedHashMap<>();
                                        for (Map.Entry<String, JSONObject> entry :
                                                entries(assets).entrySet()) {
                                            DocumentReference product =
                                                    products.document(entry.getKey());
                                            if (!transaction.get(product).exists()) {
                                                missing.put(product, entry.getValue());
                                            }
                                        }
                                        for (Map.Entry<DocumentReference, JSONObject> entry :
                                                missing.entrySet()) {
                                            Product item = product(entry.getValue());
                                            Map<String, Object> fields = new LinkedHashMap<>();
                                            fields.put("name", item.name);
                                            fields.put("category", item.category);
                                            fields.put("description", item.description);
                                            fields.put("price", (long) item.price);
                                            fields.put("stock", item.stock);
                                            fields.put("active", true);
                                            fields.put("imageUrl", item.imageUrl);
                                            transaction.set(entry.getKey(), fields);
                                        }
                                        return missing.size();
                                    } catch (IOException | JSONException error) {
                                        throw new FirebaseFirestoreException(
                                                "Không đọc được danh mục mẫu.",
                                                FirebaseFirestoreException.Code.FAILED_PRECONDITION,
                                                error);
                                    }
                                });
        return synchronization;
    }

    public static List<Product> preview(AssetManager assets) {
        List<Product> products = new ArrayList<>();
        try {
            for (JSONObject entry : entries(assets).values()) {
                products.add(product(entry));
            }
        } catch (IOException | JSONException error) {
            Log.w("StarterCatalog", "Unable to read bundled catalog", error);
        }
        return products;
    }

    public static Product preview(AssetManager assets, String id) {
        try {
            JSONObject entry = entries(assets).get(id);
            return entry == null ? null : product(entry);
        } catch (IOException | JSONException error) {
            Log.w("StarterCatalog", "Unable to read bundled product", error);
            return null;
        }
    }

    private static Product product(JSONObject item) throws JSONException {
        Product result = new Product();
        result.firestoreId = item.getString("id");
        result.name = item.getString("name");
        result.category = item.getString("category");
        result.description = item.getString("description");
        result.price = item.getLong("price");
        result.stock = item.getInt("stock");
        result.imageUrl = "file:///android_asset/" + ASSET_FOLDER + item.getString("photo");
        return result;
    }

    private static synchronized Map<String, JSONObject> entries(AssetManager assets)
            throws IOException, JSONException {
        if (items != null) {
            return items;
        }
        Map<String, JSONObject> parsed = new LinkedHashMap<>();
        try (InputStream source = assets.open(ASSET_FOLDER + "catalog.json");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = source.read(buffer)) != -1) {
                bytes.write(buffer, 0, count);
            }
            JSONArray catalog =
                    new JSONArray(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            for (int index = 0; index < catalog.length(); index++) {
                JSONObject item = catalog.getJSONObject(index);
                parsed.put(item.getString("id"), item);
            }
        }
        items = parsed;
        return items;
    }
}
