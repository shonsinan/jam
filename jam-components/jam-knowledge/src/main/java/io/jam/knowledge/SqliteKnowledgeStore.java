package io.jam.knowledge;

import io.jam.memory.BigramTokenizer;
import io.jam.memory.HashEmbedder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SQLite-backed knowledge store. Chunks are persisted in SQLite and re-indexed into an
 * in-memory list on startup; search scores fuse dense cosine (hash embedding) with sparse
 * keyword coverage at weights 0.3/0.7 — sparse coverage dominates because literal term
 * overlap matters more than semantic smoothing for short queries.
 */
public class SqliteKnowledgeStore implements KnowledgeStore {

    private static final Logger LOG = LoggerFactory.getLogger(SqliteKnowledgeStore.class);
    private static final double DENSE_WEIGHT = 0.3;

    private final Connection connection;
    private final HashEmbedder embedder = new HashEmbedder();
    private final DocumentChunker chunker = new DocumentChunker();
    private final List<ChunkEntry> index = new ArrayList<>();
    private int nextChunkSeq = 1;

    private record ChunkEntry(String chunkId, String title, String text,
            Set<String> terms, float[] vector) {
    }

    public SqliteKnowledgeStore(String dbPath) {
        try {
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("CREATE TABLE IF NOT EXISTS documents("
                        + "source TEXT PRIMARY KEY, title TEXT, ingested_at INTEGER)");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS chunks("
                        + "chunk_id TEXT PRIMARY KEY, source TEXT, seq INTEGER, text TEXT)");
            }
            reload();
        } catch (SQLException e) {
            throw new IllegalStateException("failed to open knowledge store at " + dbPath, e);
        }
    }

    /** Rebuilds the in-memory index from persisted chunks (called on startup). */
    private void reload() throws SQLException {
        index.clear();
        int maxSeq = 0;
        try (Statement st = connection.createStatement();
                ResultSet rs = st.executeQuery(
                        "SELECT c.chunk_id, c.text, d.title FROM chunks c "
                                + "LEFT JOIN documents d ON d.source = c.source ORDER BY c.chunk_id")) {
            while (rs.next()) {
                String chunkId = rs.getString(1);
                String text = rs.getString(2);
                String title = rs.getString(3);
                index.add(entry(chunkId, title, text));
                if (chunkId != null && chunkId.length() > 1 && chunkId.startsWith("c")) {
                    try {
                        maxSeq = Math.max(maxSeq, Integer.parseInt(chunkId.substring(1)));
                    } catch (NumberFormatException ignored) {
                        // skip non-numeric ids
                    }
                }
            }
        }
        nextChunkSeq = maxSeq + 1;
        LOG.info("knowledge store reloaded: {} chunks, next chunk seq {}", index.size(), nextChunkSeq);
    }

    @Override
    public synchronized int ingest(String title, String source, String text) {
        removeBySource(source);
        List<String> chunks = chunker.split(text);
        if (chunks.isEmpty()) {
            return 0;
        }
        try {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT OR REPLACE INTO documents(source, title, ingested_at) VALUES(?,?,?)")) {
                ps.setString(1, source);
                ps.setString(2, title);
                ps.setLong(3, System.currentTimeMillis());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO chunks(chunk_id, source, seq, text) VALUES(?,?,?,?)")) {
                int seq = 0;
                for (String chunk : chunks) {
                    String chunkId = String.format("c%04d", nextChunkSeq++);
                    ps.setString(1, chunkId);
                    ps.setString(2, source);
                    ps.setInt(3, seq++);
                    ps.setString(4, chunk);
                    ps.addBatch();
                    index.add(entry(chunkId, title, chunk));
                }
                ps.executeBatch();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("failed to ingest document " + source, e);
        }
        LOG.info("ingested document '{}' ({}): {} chunks", title, source, chunks.size());
        return chunks.size();
    }

    @Override
    public List<KnowledgeHit> search(String query, int topK) {
        List<String> queryBigrams = BigramTokenizer.tokenize(query);
        Set<String> queryTerms = new HashSet<>(queryBigrams);
        float[] queryVector = embedder.embed(query);
        List<KnowledgeHit> hits = new ArrayList<>();
        for (ChunkEntry entry : index) {
            double cosine = HashEmbedder.cosine(queryVector, entry.vector());
            double coverage = 0;
            if (!queryTerms.isEmpty()) {
                long covered = queryTerms.stream().filter(entry.terms()::contains).count();
                coverage = covered / (double) queryTerms.size();
            }
            double score = DENSE_WEIGHT * cosine + (1 - DENSE_WEIGHT) * coverage;
            if (score > 0) {
                hits.add(new KnowledgeHit(entry.chunkId(), entry.title(), entry.text(), score));
            }
        }
        hits.sort((a, b) -> Double.compare(b.score(), a.score()));
        return hits.size() <= topK ? hits : new ArrayList<>(hits.subList(0, Math.max(1, topK)));
    }

    @Override
    public int chunkCount() {
        return index.size();
    }

    @Override
    public int documentCount() {
        try (Statement st = connection.createStatement();
                ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM documents")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    @Override
    public synchronized int removeBySource(String source) {
        List<String> removedIds = new ArrayList<>();
        try {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT chunk_id FROM chunks WHERE source = ?")) {
                ps.setString(1, source);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        removedIds.add(rs.getString(1));
                    }
                }
            }
            if (removedIds.isEmpty()) {
                return 0;
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "DELETE FROM chunks WHERE source = ?")) {
                ps.setString(1, source);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "DELETE FROM documents WHERE source = ?")) {
                ps.setString(1, source);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("failed to remove source " + source, e);
        }
        Set<String> removed = new HashSet<>(removedIds);
        index.removeIf(entry -> removed.contains(entry.chunkId()));
        return removedIds.size();
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            LOG.debug("knowledge store close failed: {}", e.toString());
        }
    }

    private ChunkEntry entry(String chunkId, String title, String text) {
        return new ChunkEntry(chunkId, title == null ? "" : title, text,
                new HashSet<>(BigramTokenizer.tokenize(text)), embedder.embed(text));
    }
}
