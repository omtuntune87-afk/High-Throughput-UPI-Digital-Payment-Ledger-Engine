package com.upiengine.ledger.account.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.upiengine.ledger.account.domain.Vpa;
import com.upiengine.ledger.account.domain.VpaStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class VpaRepository {
    private final JdbcClient jdbc;

    public VpaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Vpa> MAPPER = new RowMapper<>() {
        @Override
        public Vpa mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new Vpa(
                    rs.getObject("id", UUID.class),
                    rs.getObject("account_id", UUID.class),
                    rs.getString("handle"),
                    VpaStatus.valueOf(rs.getString("status")),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant());
        }
    };

    public void insert(Vpa vpa) {
        jdbc.sql("""
                INSERT INTO ledger.vpas (id,account_id,handle,status,created_at,updated_at)
                VALUES (:id,:accountId,:handle,:status,:createdAt,:updatedAt)
                """)
                .param("id", vpa.id())
                .param("accountId", vpa.accountId())
                .param("handle", vpa.handle())
                .param("status", vpa.status().name())
                .param("createdAt", Timestamp.from(vpa.createdAt()))
                .param("updatedAt", Timestamp.from(vpa.updatedAt()))
                .update();
    }

    public Optional<Vpa> findById(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.vpas WHERE id=:id").param("id", id).query(MAPPER).optional();
    }

    public Optional<Vpa> findByHandle(String handle) {
        return jdbc.sql("SELECT * FROM ledger.vpas WHERE lower(handle)=lower(:handle)")
                .param("handle", handle)
                .query(MAPPER)
                .optional();
    }

    public List<Vpa> findByAccountId(UUID accountId) {
        return jdbc.sql("SELECT * FROM ledger.vpas WHERE account_id=:accountId ORDER BY created_at, id")
                .param("accountId", accountId)
                .query(MAPPER)
                .list();
    }
}
