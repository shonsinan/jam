package io.jam.memory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Hash-based embedder: maps text to a fixed-length sparse vector using bigram hashing (chapter 13).
 * Each bigram is hashed into one of {@code dims} buckets; the vector is L2-normalized.
 *
 * <p>This is not a semantic embedding—it only captures literal overlap. It is deliberately simple
 * so that results are reproducible without an external model.
 */
public class HashEmbedder {

    private final int dims;

    public HashEmbedder() {
        this(256);
    }

    public HashEmbedder(int dims) {
        this.dims = Math.max(1, dims);
    }

    public int dims() {
        return dims;
    }

    public float[] embed(String text) {
        float[] vector = new float[dims];
        List<String> bigrams = BigramTokenizer.tokenize(text);
        for (String bigram : bigrams) {
            int bucket = Math.floorMod(hash(bigram), dims);
            vector[bucket] += 1.0f;
        }
        // L2 normalize
        double norm = 0;
        for (float v : vector) {
            norm += v * v;
        }
        if (norm > 0) {
            double inv = 1.0 / Math.sqrt(norm);
            for (int i = 0; i < dims; i++) {
                vector[i] = (float) (vector[i] * inv);
            }
        }
        return vector;
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0;
        }
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
        }
        return dot; // already L2-normalized, so dot product = cosine
    }

    private static int hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return ((digest[0] & 0xFF) << 24) | ((digest[1] & 0xFF) << 16)
                    | ((digest[2] & 0xFF) << 8) | (digest[3] & 0xFF);
        } catch (Exception e) {
            return value.hashCode();
        }
    }
}
