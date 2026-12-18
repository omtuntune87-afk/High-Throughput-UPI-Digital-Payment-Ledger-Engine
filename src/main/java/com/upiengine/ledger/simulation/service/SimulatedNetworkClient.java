package com.upiengine.ledger.simulation.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

@Component
public class SimulatedNetworkClient {

    public enum Outcome { SUCCESS, FAILED, TIMEOUT }

    private final Map<String, Outcome> forcedOutcomes = new ConcurrentHashMap<>();
    private volatile Outcome defaultOutcome = Outcome.SUCCESS;

    public void forceOutcome(String referenceId, Outcome outcome) {
        forcedOutcomes.put(referenceId, outcome);
    }

    public void setDefaultOutcome(Outcome outcome) {
        this.defaultOutcome = outcome;
    }

    public void clear() {
        forcedOutcomes.clear();
        defaultOutcome = Outcome.SUCCESS;
    }

    public Outcome send(String referenceId) {
        return forcedOutcomes.getOrDefault(referenceId, defaultOutcome);
    }

    public Outcome checkStatus(String referenceId) {
        return forcedOutcomes.getOrDefault(referenceId, defaultOutcome);
    }
}
