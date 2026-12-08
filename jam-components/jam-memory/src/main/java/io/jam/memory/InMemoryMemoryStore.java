package io.jam.memory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory implementation of the three memory layers plus the session window.
 */
public class InMemoryMemoryStore implements MemoryStore {

    private static final Logger LOG = LoggerFactory.getLogger(InMemoryMemoryStore.class);

    private final Map<String, CopyOnWriteArrayList<MemoryRecord>> sessions = new ConcurrentHashMap<>();
    private final Map<String, SemanticFact> facts = new ConcurrentHashMap<>();
    private final Map<String, Episode> episodes = new ConcurrentHashMap<>();
    private final ResidentBlockRenderer residentRenderer = new ResidentBlockRenderer();

    @Override
    public void append(MemoryRecord record) {
        sessions.computeIfAbsent(record.sessionId(), key -> new CopyOnWriteArrayList<>()).add(record);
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

    @Override
    public synchronized MemoryWriteResult writeFact(SemanticFact fact) {
        if (fact == null || fact.value().isBlank()) {
            LOG.debug("writeFact rejected: blank value, scope={}", fact == null ? null : fact.scope());
            return MemoryWriteResult.REJECTED;
        }
        LOG.info("writeFact scope={} subject={} attribute={} value={}", fact.scope(),
                fact.subject(), fact.attribute(), fact.value());
        if (facts.containsKey(fact.id())) {
            return MemoryWriteResult.DUPLICATE;
        }
        List<SemanticFact> sameKey = facts.values().stream()
                .filter(existing -> existing.key().equals(fact.key()))
                .sorted(Comparator.comparingLong(SemanticFact::createdAt).reversed())
                .toList();
        Optional<SemanticFact> active = sameKey.stream().filter(SemanticFact::active).findFirst();
        if (active.isPresent()) {
            SemanticFact current = active.get();
            if (normalize(current.value()).equals(normalize(fact.value()))) {
                return MemoryWriteResult.DUPLICATE;
            }
            Optional<SemanticFact> previous = sameKey.stream()
                    .filter(existing -> existing.status() == FactStatus.SUPERSEDED
                            && normalize(existing.value()).equals(normalize(fact.value())))
                    .findFirst();
            if (previous.isPresent()) {
                facts.put(current.id(), current.supersededBy(previous.get().id()));
                facts.put(previous.get().id(), previous.get().reactivate());
                return MemoryWriteResult.REACTIVATED;
            }
            facts.put(current.id(), current.supersededBy(fact.id()));
            facts.put(fact.id(), fact);
            return MemoryWriteResult.SUPERSEDED;
        }
        Optional<SemanticFact> dormant = sameKey.stream()
                .filter(existing -> existing.status() != FactStatus.ACTIVE
                        && normalize(existing.value()).equals(normalize(fact.value())))
                .findFirst();
        if (dormant.isPresent()) {
            facts.put(dormant.get().id(), dormant.get().reactivate());
            return MemoryWriteResult.REACTIVATED;
        }
        facts.put(fact.id(), fact);
        return MemoryWriteResult.INSERTED;
    }

    @Override
    public synchronized MemoryWriteResult writeEpisode(Episode episode) {
        if (episode == null || episode.summary().isBlank()) {
            return MemoryWriteResult.REJECTED;
        }
        if (episodes.putIfAbsent(episode.id(), episode) != null) {
            return MemoryWriteResult.DUPLICATE;
        }
        return MemoryWriteResult.INSERTED;
    }

    @Override
    public List<SemanticFact> facts(String scope, int limit) {
        return facts.values().stream()
                .filter(SemanticFact::active)
                .filter(fact -> scope == null || scope.isBlank() || fact.scope().equals(scope))
                .sorted(Comparator.comparingInt(SemanticFact::importance).reversed()
                        .thenComparing(Comparator.comparingLong(SemanticFact::createdAt).reversed()))
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public List<Episode> episodes(String scope, int limit) {
        return episodes.values().stream()
                .filter(episode -> scope == null || scope.isBlank() || episode.scope().equals(scope))
                .sorted(Comparator.comparingLong(Episode::occurredAt).reversed())
                .limit(limit <= 0 ? 50 : limit)
                .toList();
    }

    @Override
    public List<SemanticFact> searchFacts(String scope, String query, int limit) {
        LOG.info("searchFacts scope={} query={} limit={}", scope, query, limit);
        if (query == null || query.isBlank()) {
            return facts(scope, limit);
        }
        List<String> tokens = List.of(query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"));
        long now = System.currentTimeMillis();
        List<SemanticFact> results = facts.values().stream()
                .filter(SemanticFact::active)
                .filter(fact -> scope == null || scope.isBlank() || fact.scope().equals(scope))
                .map(fact -> Map.entry(fact, score(fact, tokens, now)))
                .filter(entry -> entry.getValue() > 0.35)
                .sorted(Map.Entry.<SemanticFact, Double>comparingByValue().reversed())
                .limit(limit <= 0 ? 5 : limit)
                .map(Map.Entry::getKey)
                .toList();
        LOG.info("searchFacts scope={} found={} results={}", scope, results.size(),
                results.stream().map(f -> f.subject() + "/" + f.attribute() + "=" + f.value()).toList());
        return results;
    }

    @Override
    public synchronized MemoryWriteResult correct(String scope, String subject, String attribute,
            String value, String reason) {
        String effectiveScope = scope == null || scope.isBlank() ? "default" : scope;
        Optional<SemanticFact> active = facts.values().stream()
                .filter(SemanticFact::active)
                .filter(fact -> fact.scope().equals(effectiveScope)
                        && fact.subject().equalsIgnoreCase(subject)
                        && fact.attribute().equalsIgnoreCase(attribute))
                .findFirst();
        if (active.isEmpty()) {
            return MemoryWriteResult.REJECTED;
        }
        SemanticFact old = active.get();
        if (normalize(old.value()).equals(normalize(value))) {
            return MemoryWriteResult.DUPLICATE;
        }
        SemanticFact replacement = new SemanticFact("", effectiveScope, old.kind(), old.subject(),
                old.attribute(), value, old.importance(), 1.0, 3,
                "manual:" + (reason == null ? "" : reason), System.currentTimeMillis(), 0, "",
                FactStatus.ACTIVE, old.alwaysNeeded());
        facts.put(old.id(), old.supersededBy(replacement.id()));
        facts.put(replacement.id(), replacement);
        return MemoryWriteResult.SUPERSEDED;
    }

    @Override
    public synchronized int purgeSubject(String scope, String subject) {
        String effectiveScope = scope == null || scope.isBlank() ? "default" : scope;
        LOG.info("purgeSubject scope={} subject={}", effectiveScope, subject);
        List<String> ids = facts.values().stream()
                .filter(fact -> fact.scope().equals(effectiveScope)
                        && fact.subject().equalsIgnoreCase(subject))
                .map(SemanticFact::id)
                .toList();
        ids.forEach(facts::remove);
        List<String> episodeIds = episodes.values().stream()
                .filter(episode -> episode.scope().equals(effectiveScope)
                        && episode.subject().equalsIgnoreCase(subject))
                .map(Episode::id)
                .toList();
        episodeIds.forEach(episodes::remove);
        return ids.size() + episodeIds.size();
    }

    @Override
    public synchronized int sweepExpired(long now) {
        int expired = 0;
        for (SemanticFact fact : facts.values()) {
            if (fact.active() && fact.expiresAt() > 0 && fact.expiresAt() <= now) {
                facts.put(fact.id(), fact.expire());
                expired++;
            }
        }
        return expired;
    }

    @Override
    public String renderResident(String scope, int budgetTokens) {
        String effectiveScope = scope == null || scope.isBlank() ? "default" : scope;
        LOG.info("renderResident scope={} budget={}", effectiveScope, budgetTokens);
        return residentRenderer.render(effectiveScope,
                facts.values().stream().filter(fact -> fact.scope().equals(effectiveScope)).toList(),
                episodes.values().stream().filter(episode -> episode.scope().equals(effectiveScope)).toList(),
                budgetTokens);
    }

    private double score(SemanticFact fact, List<String> tokens, long now) {
        String haystack = (fact.subject() + " " + fact.attribute() + " " + fact.value())
                .toLowerCase(Locale.ROOT);
        long matches = tokens.stream().filter(token -> !token.isBlank() && haystack.contains(token)).count();
        if (matches == 0) {
            return 0;
        }
        double keyword = Math.min(1.0, matches / (double) Math.max(1, tokens.size()));
        double ageDays = Math.max(0, now - fact.createdAt()) / (24.0 * 60 * 60 * 1000);
        double recency = Math.pow(0.5, ageDays / 90.0);
        return 0.50 * keyword + 0.10 * recency + 0.08 * (fact.importance() / 3.0);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
