package com.example.petstore.utils;

import android.content.Context;

import com.example.petstore.commerce.Commerce;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class BreedCatalog {

    static final int DOG = 0;
    static final int CAT = 1;
    private static BreedCatalog instance;
    final List<Breed> breeds;
    final int dimension, coarseRows;
    final float referenceWeight, referenceFloor, petMargin;
    final float sparseWeight, sparseFloor;

    private BreedCatalog(JSONObject catalog) throws JSONException {
        JSONObject model = catalog.getJSONObject("model");
        dimension = model.getInt("dimension");
        coarseRows = model.getInt("coarse_rows");
        referenceWeight = (float) model.getDouble("reference_weight");
        referenceFloor = (float) model.getDouble("reference_floor");
        sparseWeight = (float) model.getDouble("sparse_weight");
        sparseFloor = (float) model.getDouble("sparse_floor");
        petMargin = (float) model.getDouble("pet_margin");
        JSONArray entries = catalog.getJSONArray("breeds");
        List<Breed> parsed = new ArrayList<>(entries.length());
        for (int index = 0; index < entries.length(); index++) {
            parsed.add(new Breed(entries.getJSONObject(index)));
        }
        breeds = Collections.unmodifiableList(parsed);
    }

    public static synchronized BreedCatalog load(Context context) throws IOException {
        if (instance == null) {
            try {
                byte[] json = readAsset(context, "breed_catalog.json");
                instance =
                        new BreedCatalog(new JSONObject(new String(json, StandardCharsets.UTF_8)));
            } catch (JSONException error) {
                throw new IOException("Invalid breed catalog", error);
            }
        }
        return instance;
    }

    public int size() {
        return breeds.size();
    }

    public List<String> search(CharSequence input, int limit) {
        String query = normalize(input == null ? "" : input.toString());
        List<String> matches = new ArrayList<>();
        for (Breed breed : breeds) {
            if (breed.searchTerms.contains(query)) {
                matches.add(breed.label);
                if (matches.size() == limit) {
                    break;
                }
            }
        }
        return matches;
    }

    private static String normalize(String text) {
        return Commerce.searchKey(text).replaceAll("[^a-z0-9]", "");
    }

    static byte[] readAsset(Context context, String name) throws IOException {
        try (InputStream input = context.getAssets().open(name);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    static final class Breed {

        final String label;
        final String searchTerms;
        final int species;
        final int referencePhotos;

        Breed(JSONObject item) throws JSONException {
            label = item.getString("label");
            String kind = item.getString("species");
            if ("dog".equals(kind)) {
                species = DOG;
            } else if ("cat".equals(kind)) {
                species = CAT;
            } else {
                throw new JSONException("Invalid species in breed catalog");
            }
            referencePhotos = item.getInt("reference_photos");
            StringBuilder terms =
                    new StringBuilder(normalize(label))
                            .append('|')
                            .append(normalize(item.getString("name")));
            JSONArray aliases = item.getJSONArray("aliases");
            for (int index = 0; index < aliases.length(); index++) {
                terms.append('|').append(normalize(aliases.getString(index)));
            }
            searchTerms = terms.toString();
        }
    }
}
