package com.upiengine.ledger.ledger.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.upiengine.ledger.ledger.repo.LedgerRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IntegrityService {
    private final LedgerRepository ledgerRepository;
    private final JdbcClient jdbc;
    private final Clock clock;

    public IntegrityService(LedgerRepository ledgerRepository, JdbcClient jdbc, Clock clock) {
        this.ledgerRepository = ledgerRepository;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<LedgerRepository.ReconciliationMismatch> findMismatches() {
        return ledgerRepository.findBalanceMismatches();
    }

    @Transactional
    public Map<String, Object> runDailySettlement(LocalDate businessDate) {
        Long debits = jdbc.sql("SELECT COALESCE(SUM(amount_paise),0) FROM ledger.journal_lines WHERE direction='DEBIT'").query(Long.class).single();
        Long credits = jdbc.sql("SELECT COALESCE(SUM(amount_paise),0) FROM ledger.journal_lines WHERE direction='CREDIT'").query(Long.class).single();
        long d = debits == null ? 0L : debits;
        long c = credits == null ? 0L : credits;
        String status = (d == c) ? "BALANCED" : "MISMATCH";
        jdbc.sql("""
                INSERT INTO ledger.settlement_batches (id,business_date,type,total_debits,total_credits,status,details,created_at)
                VALUES (:id,:date,'DAILY_SIMULATED',:d,:c,:status,CAST(:details AS jsonb),:now)
                ON CONFLICT (business_date, type) DO UPDATE SET total_debits=:d,total_credits=:c,status=:status,details=CAST(:details AS jsonb),created_at=:now
                """)
                .param("id", UUID.randomUUID())
                .param("date", businessDate)
                .param("d", d)
                .param("c", c)
                .param("status", status)
                .param("details", "{\"scope\":\"simulated_all_time_totals\"}")
                .param("now", Timestamp.from(Instant.now(clock)))
                .update();
        return Map.of("businessDate", businessDate.toString(), "totalDebits", d, "totalCredits", c, "status", status);
    }
}
