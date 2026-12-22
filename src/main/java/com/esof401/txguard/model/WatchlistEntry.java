package com.esof401.txguard.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A blacklist record: normalized (lowercase) address and its threat label.
 * Also used as the JSON entry type of threat-intel.json.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WatchlistEntry(String address, String label) {
}
