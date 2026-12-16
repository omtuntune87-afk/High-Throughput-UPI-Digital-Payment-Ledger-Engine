package com.upiengine.ledger.account.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.upiengine.ledger.account.domain.Account;
import com.upiengine.ledger.account.domain.AccountStatus;
import com.upiengine.ledger.account.domain.AccountType;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {
    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Account> MAPPER = new RowMapper<>() {
        @Override
        public Account mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new Account(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    AccountType.valueOf(rs.getString("account_type")),
                    AccountStatus.valueOf(rs.getString("status")),
                    rs.getString("currency"),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant(),
                    rs.getLong("version"));
        }
    };

    public void insert(Account account) {
        jdbc.sql("""
                INSERT INTO ledger.accounts (id,user_id,account_type,status,currency,created_at,updated_at,version)
                VALUES (:id,:userId,:accountType,:status,:currency,:createdAt,:updatedAt,:version)
                """)
                .param("id", account.id())
                .param("userId", account.userId())
                .param("accountType", account.accountType().name())
                .param("status", account.status().name())
                .param("currency", account.currency())
                .param("createdAt", Timestamp.from(account.createdAt()))
                .param("updatedAt", Timestamp.from(account.updatedAt()))
                .param("version", account.version())
                .update();
    }

    public Optional<Account> findById(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.accounts WHERE id=:id").param("id", id).query(MAPPER).optional();
    }

    public Optional<Account> findByIdAndUserId(UUID id, UUID userId) {
        return jdbc.sql("SELECT * FROM ledger.accounts WHERE id=:id AND user_id=:userId")
                .param("id", id)
                .param("userId", userId)
                .query(MAPPER)
                .optional();
    }

    public List<Account> findByUserId(UUID userId) {
        return jdbc.sql("SELECT * FROM ledger.accounts WHERE user_id=:userId ORDER BY created_at, id")
                .param("userId", userId)
                .query(MAPPER)
                .list();
    }
}
