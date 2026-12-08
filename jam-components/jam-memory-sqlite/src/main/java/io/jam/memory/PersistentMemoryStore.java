package io.jam.memory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persistent memory store backed by SQLite (chapter 13 design).
 *
 * <p>Three storage layers:
 * <ul>
 *   <li>Structural table — SQLite {@code entries} table, one row per fact, indexed by scope</li>
 *   <li>Inverted index — in-memory {@code Map<bigram, Set<entryId>>}, rebuilt on startup</li>
 *   <li>Vector index — in-memory {@code Map<entryId, float[]>} hash embeddings, rebuilt on startup</li>
 * </ul>
 *
 * <p>Scope is the hard isolation boundary: every query includes {@code WHERE scope = ?}.
 * Cross-scope retrieval is impossible at the SQL level.
 */
public class PersistentMemoryStore implements MemoryStore, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(PersistentMemoryStore.class);

    private final Connection conn;
    private final HashEmbedder embedder = new HashEmbedder(256);
    private final ResidentBlockRenderer residentRenderer = new ResidentBlockRenderer();

    private final Map<String, float[]> vectors = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Integer>> docTokens = new ConcurrentHashMap<>();
    private final Map<String, Integer> docLen = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> postings = new ConcurrentHashMap<>();
    private final Map<String, Episode> episodes = new ConcurrentHashMap<>();
    private final Map<String, List<MemoryRecord>> sessions = new ConcurrentHashMap<>();

    /** SPI default constructor. Uses {@code -Djam.memory.db-path} or a temp file. */
    public PersistentMemoryStore() throws SQLException {
        this(resolveDbPath());
    }

    public PersistentMemoryStore(String dbPath) throws SQLException {
        LOG.debug("PersistentMemoryStore init: dbPath={}", dbPath);
        this.conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
        initSchema();
        rebuildIndexes();
        LOG.info("PersistentMemoryStore initialized at {} with {} facts, {} episodes",
                dbPath, vectors.size(), episodes.size());
    }

    private static String resolveDbPath() {
        String path = System.getProperty("jam.memory.db-path");
        if (path == null || path.isBlank()) {
            path = System.getenv("JAM_MEMORY_DB_PATH");
        }
        if (path == null || path.isBlank()) {
            path = System.getProperty("java.io.tmpdir") + "/jam-memory.sqlite";
        }
        return path;
    }

    private void initSchema() throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS entries (
                        entry_id      TEXT PRIMARY KEY,
                        scope         TEXT NOT NULL,
                        kind          TEXT NOT NULL,
                        subject       TEXT NOT NULL,
                        attribute     TEXT NOT NULL,
                        value         TEXT NOT NULL,
                        importance    INTEGER NOT NULL DEFAULT 1,
                        confidence    REAL NOT NULL DEFAULT 0.8,
                        trust         INTEGER NOT NULL DEFAULT 1,
                        source        TEXT NOT NULL DEFAULT '',
                        created_at    INTEGER NOT NULL,
                        expires_at    INTEGER NOT NULL DEFAULT 0,
                        content_hash  TEXT NOT NULL DEFAULT '',
                        superseded_by TEXT NOT NULL DEFAULT '',
                        status        TEXT NOT NULL DEFAULT 'ACTIVE',
                        always_needed INTEGER NOT NULL DEFAULT 1
                    )
                    """);
            stmt.executeUpdate(
                    "CREATE INDEX IF NOT EXISTS idx_entries_scope ON entries (scope, kind, subject, attribute)");
            stmt.executeUpdate(
                    "CREATE INDEX IF NOT EXISTS idx_entries_status ON entries (scope, status)");
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS episodes (
                        episode_id    TEXT PRIMARY KEY,
                        scope         TEXT NOT NULL,
                        kind          TEXT NOT NULL DEFAULT 'event',
                        summary       TEXT NOT NULL,
                        subject       TEXT NOT NULL DEFAULT '',
                        occurred_at   INTEGER NOT NULL,
                        source_turns  TEXT NOT NULL DEFAULT ''
                    )
                    """);
            stmt.executeUpdate(
                    "CREATE INDEX IF NOT EXISTS idx_episodes_scope ON episodes (scope, occurred_at)");
        }
    }

    private void rebuildIndexes() throws SQLException {
        LOG.debug("rebuildIndexes: starting");
        int factCount = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT entry_id, scope, kind, subject, attribute, value FROM entries WHERE status = 'ACTIVE'")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String id = rs.getString("entry_id");
                    String scope = rs.getString("scope");
                    String text = rs.getString("subject") + " · "
                            + rs.getString("attribute") + "：" + rs.getString("value");
                    indexEntry(id, text);
                    LOG.debug("rebuildIndexes: indexed fact id={} scope={}", id, scope);
                    factCount++;
                }
            }
        }
        int episodeCount = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT episode_id, scope, kind, summary, subject, occurred_at, source_turns FROM episodes")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Episode ep = new Episode(
                            rs.getString("episode_id"), rs.getString("scope"), rs.getString("kind"),
                            rs.getString("summary"), rs.getString("subject"), rs.getLong("occurred_at"),
                            parseTurns(rs.getString("source_turns")));
                    episodes.put(ep.id(), ep);
                    LOG.debug("rebuildIndexes: loaded episode id={} scope={}", ep.id(), ep.scope());
                    episodeCount++;
                }
            }
        }
        LOG.debug("rebuildIndexes: done, {} facts, {} episodes, {} postings, {} vectors",
                factCount, episodeCount, postings.size(), vectors.size());
    }

    private void indexEntry(String entryId, String text) {
        List<String> tokens = BigramTokenizer.tokenize(text);
        Map<String, Integer> counts = new HashMap<>();
        for (String token : tokens) {
            counts.merge(token, 1, Integer::sum);
        }
        docTokens.put(entryId, counts);
        docLen.put(entryId, tokens.size());
        for (String token : counts.keySet()) {
            postings.computeIfAbsent(token, k -> ConcurrentHashMap.newKeySet()).add(entryId);
        }
        vectors.put(entryId, embedder.embed(text));
    }

    private void unindexEntry(String entryId) {
        Map<String, Integer> tokens = docTokens.remove(entryId);
        if (tokens != null) {
            for (String token : tokens.keySet()) {
                Set<String> ids = postings.get(token);
                if (ids != null) {
                    ids.remove(entryId);
                    if (ids.isEmpty()) {
                        postings.remove(token);
                    }
                }
            }
        }
        vectors.remove(entryId);
        docLen.remove(entryId);
    }

    // ---- session records (ephemeral) ----

    @Override
    public void append(MemoryRecord record) {
        sessions.computeIfAbsent(record.sessionId(), k -> Collections.synchronizedList(new ArrayList<>()))
                .add(record);
    }

    @Override
    public List<MemoryRecord> load(String sessionId, int limit) {
        List<MemoryRecord> records = sessions.get(sessionId);
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        if (limit <= 0 || records.size() <= limit) {
            return new ArrayList<>(records);
        }
        return new ArrayList<>(records.subList(records.size() - limit, records.size()));
    }

    @Override
    public void clear(String sessionId) {
        sessions.remove(sessionId);
    }

    // ---- semantic facts (persistent) ----

    @Override
    public synchronized MemoryWriteResult writeFact(SemanticFact fact) {
        if (fact == null || fact.value().isBlank()) {
            LOG.debug("writeFact rejected: blank value, scope={}", fact == null ? null : fact.scope());
            return MemoryWriteResult.REJECTED;
        }
        LOG.info("writeFact scope={} subject={} attribute={} value={}", fact.scope(),
                fact.subject(), fact.attribute(), fact.value());
        if (factExists(fact.id())) {
            LOG.debug("writeFact result=DUPLICATE(id exists) scope={} id={}", fact.scope(), fact.id());
            return MemoryWriteResult.DUPLICATE;
        }
        Optional<SemanticFact> active = findActive(fact.scope(), fact.kind(),
                fact.subject(), fact.attribute());
        if (active.isPresent()) {
            SemanticFact current = active.get();
            LOG.debug("writeFact found active scope={} currentId={} currentValue={}",
                    fact.scope(), current.id(), current.value());
            if (normalize(current.value()).equals(normalize(fact.value()))) {
                LOG.debug("writeFact result=DUPLICATE(same value) scope={}", fact.scope());
                return MemoryWriteResult.DUPLICATE;
            }
            Optional<SemanticFact> dormant = findSupersededWithValue(fact.scope(), fact.kind(),
                    fact.subject(), fact.attribute(), fact.value());
            if (dormant.isPresent()) {
                LOG.debug("writeFact result=REACTIVATED scope={} dormantId={}", fact.scope(), dormant.get().id());
                supersede(current.id(), dormant.get().id());
                reactivate(dormant.get().id());
                unindexEntry(current.id());
                indexEntry(dormant.get().id(), renderFact(dormant.get()));
                return MemoryWriteResult.REACTIVATED;
            }
            LOG.debug("writeFact result=SUPERSEDED scope={} oldId={} newId={}",
                    fact.scope(), current.id(), fact.id());
            supersede(current.id(), fact.id());
            insertFact(fact);
            unindexEntry(current.id());
            indexEntry(fact.id(), renderFact(fact));
            return MemoryWriteResult.SUPERSEDED;
        }
        Optional<SemanticFact> dormant = findSupersededWithValue(fact.scope(), fact.kind(),
                fact.subject(), fact.attribute(), fact.value());
        if (dormant.isPresent()) {
            LOG.debug("writeFact result=REACTIVATED(no active) scope={} dormantId={}",
                    fact.scope(), dormant.get().id());
            reactivate(dormant.get().id());
            indexEntry(dormant.get().id(), renderFact(dormant.get()));
            return MemoryWriteResult.REACTIVATED;
        }
        LOG.debug("writeFact result=INSERTED scope={} id={}", fact.scope(), fact.id());
        insertFact(fact);
        indexEntry(fact.id(), renderFact(fact));
        return MemoryWriteResult.INSERTED;
    }

    @Override
    public synchronized MemoryWriteResult writeEpisode(Episode episode) {
        if (episode == null || episode.summary().isBlank()) {
            LOG.debug("writeEpisode rejected: blank summary");
            return MemoryWriteResult.REJECTED;
        }
        LOG.debug("writeEpisode scope={} id={} summary={}", episode.scope(), episode.id(), episode.summary());
        if (episodes.putIfAbsent(episode.id(), episode) != null) {
            LOG.debug("writeEpisode result=DUPLICATE id={}", episode.id());
            return MemoryWriteResult.DUPLICATE;
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO episodes (episode_id, scope, kind, summary, subject, occurred_at, source_turns) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, episode.id());
            ps.setString(2, episode.scope());
            ps.setString(3, episode.kind());
            ps.setString(4, episode.summary());
            ps.setString(5, episode.subject());
            ps.setLong(6, episode.occurredAt());
            ps.setString(7, String.join(",", episode.sourceTurns()));
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.warn("Failed to persist episode {}", episode.id(), e);
        }
        return MemoryWriteResult.INSERTED;
    }

    @Override
    public List<SemanticFact> facts(String scope, int limit) {
        String s = normalizeScope(scope);
        LOG.debug("facts scope={} limit={}", s, limit);
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM entries WHERE scope = ? AND status = 'ACTIVE' ORDER BY importance DESC, created_at DESC LIMIT ?")) {
            ps.setString(1, s);
            ps.setInt(2, limit <= 0 ? 50 : limit);
            List<SemanticFact> result = collectFacts(ps.executeQuery());
            LOG.debug("facts scope={} returned={}", s, result.size());
            return result;
        } catch (SQLException e) {
            LOG.warn("Failed to query facts for scope {}", s, e);
            return List.of();
        }
    }

    @Override
    public List<Episode> episodes(String scope, int limit) {
        String s = normalizeScope(scope);
        return episodes.values().stream()
                .filter(ep -> ep.scope().equals(s))
                .sorted(Comparator.comparingLong(Episode::occurredAt).reversed())
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public List<SemanticFact> searchFacts(String scope, String query, int limit) {
        String s = normalizeScope(scope);
        LOG.info("searchFacts scope={} query={} limit={}", s, query, limit);
        if (query == null || query.isBlank()) {
            return facts(scope, limit);
        }
        Set<String> candidateIds = getActiveIds(s);
        LOG.debug("searchFacts scope={} candidates={}", s, candidateIds.size());
        if (candidateIds.isEmpty()) {
            LOG.info("searchFacts scope={} found=0 results=[]", s);
            return List.of();
        }
        float[] queryVector = embedder.embed(query);
        List<String> queryTokens = BigramTokenizer.tokenize(query);
        LOG.debug("searchFacts scope={} queryTokens={}", s, queryTokens);
        long now = System.currentTimeMillis();
        List<Map.Entry<SemanticFact, Double>> scored = new ArrayList<>();
        for (String id : candidateIds) {
            SemanticFact fact = getFact(id);
            if (fact == null) {
                continue;
            }
            double vectorScore = HashEmbedder.cosine(queryVector, vectors.get(id));
            double keywordScore = keywordOverlap(id, queryTokens);
            double recency = Math.pow(0.5, ageDays(fact.createdAt(), now) / 90.0);
            double importanceScore = fact.importance() / 3.0;
            double total = 0.50 * vectorScore + 0.32 * keywordScore + 0.10 * recency + 0.08 * importanceScore;
            LOG.debug("searchFacts scope={} scoring id={} subject={} vec={} kw={} rec={} imp={} total={}",
                    s, id, fact.subject(),
                    String.format("%.4f", vectorScore), String.format("%.4f", keywordScore),
                    String.format("%.4f", recency), String.format("%.4f", importanceScore),
                    String.format("%.4f", total));
            if (total > 0.35) {
                scored.add(Map.entry(fact, total));
            }
        }
        scored.sort(Map.Entry.<SemanticFact, Double>comparingByValue().reversed());
        List<SemanticFact> results = scored.stream()
                .limit(limit <= 0 ? 5 : limit)
                .map(Map.Entry::getKey)
                .toList();
        LOG.info("searchFacts scope={} found={} results={}", s, results.size(),
                results.stream().map(f -> f.subject() + "/" + f.attribute() + "=" + f.value()).toList());
        return results;
    }

    @Override
    public synchronized MemoryWriteResult correct(String scope, String subject, String attribute,
            String value, String reason) {
        String s = normalizeScope(scope);
        LOG.debug("correct scope={} subject={} attribute={}", s, subject, attribute);
        Optional<SemanticFact> active = findActive(s, null, subject, attribute);
        if (active.isEmpty()) {
            LOG.debug("correct result=REJECTED(no active) scope={}", s);
            return MemoryWriteResult.REJECTED;
        }
        SemanticFact old = active.get();
        if (normalize(old.value()).equals(normalize(value))) {
            return MemoryWriteResult.DUPLICATE;
        }
        SemanticFact replacement = new SemanticFact("", s, old.kind(), old.subject(),
                old.attribute(), value, old.importance(), 1.0, 3,
                "manual:" + (reason == null ? "" : reason), System.currentTimeMillis(), 0, "",
                FactStatus.ACTIVE, old.alwaysNeeded());
        supersede(old.id(), replacement.id());
        insertFact(replacement);
        unindexEntry(old.id());
        indexEntry(replacement.id(), renderFact(replacement));
        return MemoryWriteResult.SUPERSEDED;
    }

    @Override
    public synchronized int purgeSubject(String scope, String subject) {
        String s = normalizeScope(scope);
        LOG.info("purgeSubject scope={} subject={}", s, subject);
        int removed = 0;
        List<String> factIds = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT entry_id FROM entries WHERE scope = ? AND subject = ?")) {
            ps.setString(1, s);
            ps.setString(2, subject);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    factIds.add(rs.getString("entry_id"));
                }
            }
        } catch (SQLException e) {
            LOG.warn("Failed to query facts for purge", e);
        }
        LOG.debug("purgeSubject scope={} subject={} factIds={}", s, subject, factIds);
        for (String id : factIds) {
            deleteFact(id);
            unindexEntry(id);
            removed++;
        }
        List<String> episodeIds = episodes.values().stream()
                .filter(ep -> ep.scope().equals(s) && ep.subject().equalsIgnoreCase(subject))
                .map(Episode::id)
                .toList();
        for (String id : episodeIds) {
            episodes.remove(id);
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM episodes WHERE episode_id = ?")) {
                ps.setString(1, id);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOG.warn("Failed to delete episode {}", id, e);
            }
            removed++;
        }
        return removed;
    }

    @Override
    public synchronized int sweepExpired(long now) {
        int expired = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE entries SET status = 'EXPIRED' WHERE status = 'ACTIVE' AND expires_at > 0 AND expires_at <= ?")) {
            ps.setLong(1, now);
            expired = ps.executeUpdate();
        } catch (SQLException e) {
            LOG.warn("Failed to sweep expired facts", e);
        }
        if (expired > 0) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT entry_id FROM entries WHERE status = 'EXPIRED'")) {
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        unindexEntry(rs.getString("entry_id"));
                    }
                }
            } catch (SQLException e) {
                LOG.warn("Failed to unindex expired facts", e);
            }
        }
        return expired;
    }

    @Override
    public String renderResident(String scope, int budgetTokens) {
        String s = normalizeScope(scope);
        LOG.info("renderResident scope={} budget={}", s, budgetTokens);
        return residentRenderer.render(s, facts(s, 100), episodes(s, 50), budgetTokens);
    }

    // ---- SQL helpers ----

    private void insertFact(SemanticFact fact) {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT OR REPLACE INTO entries
                (entry_id, scope, kind, subject, attribute, value, importance, confidence, trust,
                 source, created_at, expires_at, content_hash, superseded_by, status, always_needed)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ps.setString(1, fact.id());
            ps.setString(2, fact.scope());
            ps.setString(3, fact.kind().name());
            ps.setString(4, fact.subject());
            ps.setString(5, fact.attribute());
            ps.setString(6, fact.value());
            ps.setInt(7, fact.importance());
            ps.setDouble(8, fact.confidence());
            ps.setInt(9, fact.trust());
            ps.setString(10, fact.source());
            ps.setLong(11, fact.createdAt());
            ps.setLong(12, fact.expiresAt());
            ps.setString(13, contentHash(fact));
            ps.setString(14, fact.supersededBy());
            ps.setString(15, fact.status().name());
            ps.setInt(16, fact.alwaysNeeded() ? 1 : 0);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to insert fact " + fact.id(), e);
        }
    }

    private boolean factExists(String id) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM entries WHERE entry_id = ?")) {
            ps.setString(1, id);
            return ps.executeQuery().next();
        } catch (SQLException e) {
            return false;
        }
    }

    private Optional<SemanticFact> findActive(String scope, FactKind kind, String subject, String attribute) {
        String sql = "SELECT * FROM entries WHERE scope = ? AND status = 'ACTIVE' AND subject = ? AND attribute = ?";
        if (kind != null) {
            sql += " AND kind = ?";
        }
        sql += " LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, scope);
            ps.setString(2, subject);
            ps.setString(3, attribute);
            if (kind != null) {
                ps.setString(4, kind.name());
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapFact(rs));
                }
            }
        } catch (SQLException e) {
            LOG.warn("Failed to find active fact", e);
        }
        return Optional.empty();
    }

    private Optional<SemanticFact> findSupersededWithValue(String scope, FactKind kind,
            String subject, String attribute, String value) {
        String sql = "SELECT * FROM entries WHERE scope = ? AND status = 'SUPERSEDED' AND subject = ? AND attribute = ? AND LOWER(value) = LOWER(?)";
        if (kind != null) {
            sql += " AND kind = ?";
        }
        sql += " LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, scope);
            ps.setString(2, subject);
            ps.setString(3, attribute);
            ps.setString(4, value);
            if (kind != null) {
                ps.setString(5, kind.name());
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapFact(rs));
                }
            }
        } catch (SQLException e) {
            LOG.warn("Failed to find superseded fact", e);
        }
        return Optional.empty();
    }

    private void supersede(String oldId, String newId) {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE entries SET status = 'SUPERSEDED', superseded_by = ? WHERE entry_id = ?")) {
            ps.setString(1, newId);
            ps.setString(2, oldId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to supersede " + oldId, e);
        }
    }

    private void reactivate(String id) {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE entries SET status = 'ACTIVE', superseded_by = '' WHERE entry_id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to reactivate " + id, e);
        }
    }

    private void deleteFact(String id) {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM entries WHERE entry_id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.warn("Failed to delete fact {}", id, e);
        }
    }

    private SemanticFact getFact(String id) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM entries WHERE entry_id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapFact(rs);
                }
            }
        } catch (SQLException e) {
            LOG.warn("Failed to get fact {}", id, e);
        }
        return null;
    }

    private Set<String> getActiveIds(String scope) {
        Set<String> ids = ConcurrentHashMap.newKeySet();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT entry_id FROM entries WHERE scope = ? AND status = 'ACTIVE'")) {
            ps.setString(1, scope);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString("entry_id"));
                }
            }
        } catch (SQLException e) {
            LOG.warn("Failed to get active ids for scope {}", scope, e);
        }
        return ids;
    }

    private List<SemanticFact> collectFacts(ResultSet rs) throws SQLException {
        List<SemanticFact> result = new ArrayList<>();
        while (rs.next()) {
            result.add(mapFact(rs));
        }
        return result;
    }

    private SemanticFact mapFact(ResultSet rs) throws SQLException {
        return new SemanticFact(
                rs.getString("entry_id"), rs.getString("scope"), FactKind.valueOf(rs.getString("kind")),
                rs.getString("subject"), rs.getString("attribute"), rs.getString("value"),
                rs.getInt("importance"), rs.getDouble("confidence"), rs.getInt("trust"),
                rs.getString("source"), rs.getLong("created_at"), rs.getLong("expires_at"),
                rs.getString("superseded_by"), FactStatus.valueOf(rs.getString("status")),
                rs.getInt("always_needed") != 0);
    }

    private double keywordOverlap(String docId, List<String> queryTokens) {
        Map<String, Integer> docTokenCounts = docTokens.get(docId);
        if (docTokenCounts == null || docTokenCounts.isEmpty() || queryTokens.isEmpty()) {
            return 0;
        }
        long matched = queryTokens.stream().filter(docTokenCounts::containsKey).count();
        return matched == 0 ? 0 : Math.min(1.0, (double) matched / queryTokens.size());
    }

    private String renderFact(SemanticFact fact) {
        return fact.subject() + " · " + fact.attribute() + "：" + fact.value();
    }

    private String contentHash(SemanticFact fact) {
        String text = normalize(fact.subject()) + "|" + normalize(fact.attribute()) + "|" + normalize(fact.value());
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-1")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private List<String> parseTurns(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return List.of(text.split(","));
    }

    private static double ageDays(long createdAt, long now) {
        return Math.max(0, (now - createdAt) / (24.0 * 60 * 60 * 1000));
    }

    private static String normalizeScope(String scope) {
        return scope == null || scope.isBlank() ? "default" : scope.trim();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    @Override
    public void close() {
        try {
            if (conn != null && !conn.isClosed()) {
                conn.close();
            }
        } catch (SQLException e) {
            LOG.warn("Failed to close database connection", e);
        }
    }
}
