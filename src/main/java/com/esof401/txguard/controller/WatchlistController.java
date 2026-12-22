package com.esof401.txguard.controller;

import com.esof401.txguard.model.WatchlistEntry;
import com.esof401.txguard.model.WatchlistRequest;
import com.esof401.txguard.service.ThreatIntelStore;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/watchlist")
public class WatchlistController {

    private static final Logger log = LoggerFactory.getLogger(WatchlistController.class);

    private final ThreatIntelStore threatIntelStore;

    public WatchlistController(ThreatIntelStore threatIntelStore) {
        this.threatIntelStore = threatIntelStore;
    }

    @GetMapping
    public List<WatchlistEntry> list() {
        List<WatchlistEntry> entries = threatIntelStore.getBlacklist();
        log.atInfo()
                .addKeyValue("watchlistSize", entries.size())
                .log("Watchlist listed");
        return entries;
    }

    @PostMapping
    public WatchlistEntry add(@Valid @RequestBody WatchlistRequest request) {
        ThreatIntelStore.WatchlistAddResult result =
                threatIntelStore.addToBlacklist(request.address(), request.label());
        WatchlistEntry entry = result.entry();

        if (result.added()) {
            log.atWarn()
                    .addKeyValue("address", entry.address())
                    .addKeyValue("label", entry.label())
                    .log("Watchlist updated");
        } else {
            log.atInfo()
                    .addKeyValue("address", entry.address())
                    .log("Watchlist entry already exists; existing record kept");
        }
        return entry;
    }
}
