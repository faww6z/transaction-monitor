package com.fawwaz.transactionmonitor.risk;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class RiskEvidence {
    private final JdbcClient jdbc;

    public RiskEvidence(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void save(long scoreId, BehavioralDetector.Factor factor) {
        jdbc.sql("INSERT INTO risk_factors (risk_score_id, code, detail, points) VALUES (?, ?, ?, ?)")
                .params(scoreId, factor.code(), factor.detail(), factor.points()).update();
    }

    public List<BehavioralDetector.Factor> find(long scoreId) {
        return jdbc.sql("SELECT code, detail, points FROM risk_factors WHERE risk_score_id = ? ORDER BY code")
                .param(scoreId).query(BehavioralDetector.Factor.class).list();
    }
}
