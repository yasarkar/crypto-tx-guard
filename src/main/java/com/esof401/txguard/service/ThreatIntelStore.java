package com.esof401.txguard.service;

import com.esof401.txguard.model.AddressNormalizer;
import com.esof401.txguard.model.WatchlistEntry;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory threat intelligence loaded from threat-intel.json at startup.
 * All addresses are normalized to lowercase before they are stored.
 * The blacklist can grow at runtime through POST /api/watchlist.
 */
@Service
public class ThreatIntelStore {

    public static final String DEFAULT_WATCHLIST_LABEL = "Manual Watchlist Entry (Runtime)";

    private final Map<String, String> blacklist = new ConcurrentHashMap<>();
    private final Map<String, String> verifiedProtocols = new ConcurrentHashMap<>();

    public ThreatIntelStore(ObjectMapper objectMapper,
                            @Value("${txguard.threat-intel.path:classpath:threat-intel.json}") Resource threatIntelResource,
                            MeterRegistry meterRegistry) {
        ThreatIntelFile file = readFile(objectMapper, threatIntelResource);
        loadInto(file.blacklist(), blacklist, "blacklist");
        loadInto(file.verifiedProtocols(), verifiedProtocols, "verifiedProtocols");
        Gauge.builder("txguard.watchlist.size", blacklist, map -> map.size())
                .description("Number of addresses in the in-memory blacklist")
                .register(meterRegistry);
    }

    public boolean isBlacklisted(String address) {
        String normalized = AddressNormalizer.normalize(address);
        return normalized != null && blacklist.containsKey(normalized);
    }

    public Optional<String> blacklistLabel(String address) {
        String normalized = AddressNormalizer.normalize(address);
        return normalized == null ? Optional.empty() : Optional.ofNullable(blacklist.get(normalized));
    }

    public boolean isVerifiedProtocol(String address) {
        String normalized = AddressNormalizer.normalize(address);
        return normalized != null && verifiedProtocols.containsKey(normalized);
    }

    public Optional<String> verifiedProtocolLabel(String address) {
        String normalized = AddressNormalizer.normalize(address);
        return normalized == null ? Optional.empty() : Optional.ofNullable(verifiedProtocols.get(normalized));
    }

    /**
     * Returns a snapshot of the blacklist sorted by address.
     */
    public List<WatchlistEntry> getBlacklist() {
        return blacklist.entrySet().stream()
                .map(entry -> new WatchlistEntry(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(WatchlistEntry::address))
                .toList();
    }

    /**
     * Adds a blacklist entry at runtime. The address is normalized and validated first.
     * A duplicate address is not added again: the existing record and label are kept,
     * and the result reports {@code added = false}.
     */
    public WatchlistAddResult addToBlacklist(String rawAddress, String label) {
        String address = AddressNormalizer.normalizeValid(rawAddress);
        if (address == null) {
            throw InvalidRequestException.invalidAddress("address");
        }
        String effectiveLabel = (label == null || label.isBlank()) ? DEFAULT_WATCHLIST_LABEL : label.trim();
        String existingLabel = blacklist.putIfAbsent(address, effectiveLabel);
        if (existingLabel == null) {
            return new WatchlistAddResult(new WatchlistEntry(address, effectiveLabel), true);
        }
        return new WatchlistAddResult(new WatchlistEntry(address, existingLabel), false);
    }

    public record WatchlistAddResult(WatchlistEntry entry, boolean added) {
    }

    private static ThreatIntelFile readFile(ObjectMapper objectMapper, Resource resource) {
        try (InputStream stream = resource.getInputStream()) {
            ThreatIntelFile file = objectMapper.readValue(stream, ThreatIntelFile.class);
            if (file == null) {
                throw new IllegalStateException("Threat intel file is empty: " + resource);
            }
            return file;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read threat intel file: " + resource, e);
        }
    }

    private static void loadInto(List<WatchlistEntry> entries, Map<String, String> target, String section) {
        if (entries == null) {
            return;
        }
        for (WatchlistEntry entry : entries) {
            String address = entry == null ? null : AddressNormalizer.normalizeValid(entry.address());
            if (address == null) {
                throw new IllegalStateException("Invalid address in threat intel section '" + section + "': "
                        + (entry == null ? null : entry.address()));
            }
            String label = entry.label() == null ? "" : entry.label().trim();
            target.put(address, label);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ThreatIntelFile(List<WatchlistEntry> blacklist, List<WatchlistEntry> verifiedProtocols) {
    }
}
