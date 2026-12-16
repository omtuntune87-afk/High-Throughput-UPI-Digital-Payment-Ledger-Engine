package com.upiengine.ledger.auth.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.upiengine.ledger.auth.domain.RefreshToken;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshTokenRepository {
    private final JdbcClient jdbc;

    public RefreshTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<RefreshToken> MAPPER = new RowMapper<>() {
        @Override
        public RefreshToken mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new RefreshToken(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("family_id", UUID.class),
                    rs.getString("token_hash"),
                    rs.getTimestamp("issued_at").toInstant(),
                    rs.getTimestamp("expires_at").toInstant(),
                    rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant(),
                    rs.getObject("replaced_by_token_id", UUID.class),
                    rs.getTimestamp("reuse_detected_at") == null ? null : rs.getTimestamp("reuse_detected_at").toInstant());
        }
    };

    public void insert(RefreshToken token) {
        jdbc.sql("""
                INSERT INTO ledger.refresh_tokens
                (id,user_id,family_id,token_hash,issued_at,expires_at,revoked_at,replaced_by_token_id,reuse_detected_at)
                VALUES (:id,:userId,:familyId,:tokenHash,:issuedAt,:expiresAt,:revokedAt,:replacedByTokenId,:reuseDetectedAt)
                """)
                .param("id", token.id())
                .param("userId", token.userId())
                .param("familyId", token.familyId())
                .param("tokenHash", token.tokenHash())
                .param("issuedAt", ts(token.issuedAt()))
                .param("expiresAt", ts(token.expiresAt()))
                .param("revokedAt", ts(token.revokedAt()))
                .param("replacedByTokenId", token.replacedByTokenId())
                .param("reuseDetectedAt", ts(token.reuseDetectedAt()))
                .update();
    }

    public Optional<RefreshToken> findByHash(String tokenHash) {
        return jdbc.sql("SELECT * FROM ledger.refresh_tokens WHERE token_hash=:hash")
                .param("hash", tokenHash)
                .query(MAPPER)
                .optional();
    }

    public Optional<RefreshToken> findByHashForUpdate(String tokenHash) {
        return jdbc.sql("SELECT * FROM ledger.refresh_tokens WHERE token_hash=:hash FOR UPDATE")
                .param("hash", tokenHash)
                .query(MAPPER)
                .optional();
    }

    /**
     * Atomically revokes an active (not revoked, not expired) token. Returns rows updated.
     */
    public int revokeActiveById(UUID id, Instant now, UUID replacedByTokenId) {
        return jdbc.sql("""
                UPDATE ledger.refresh_tokens
                SET revoked_at = :now,
                    replaced_by_token_id = :replacedByTokenId
                WHERE id = :id
                  AND revoked_at IS NULL
                  AND expires_at > :now
                """)
                .param("now", ts(now))
                .param("replacedByTokenId", replacedByTokenId)
                .param("id", id)
                .update();
    }

    public void revokeById(UUID id, Instant revokedAt) {
        jdbc.sql("""
                UPDATE ledger.refresh_tokens
                SET revoked_at = COALESCE(revoked_at, :revokedAt)
                WHERE id = :id
                """)
                .param("revokedAt", ts(revokedAt))
                .param("id", id)
                .update();
    }

    public void revokeFamily(UUID familyId, Instant revokedAt, Instant reuseDetectedAt) {
        jdbc.sql("""
                UPDATE ledger.refresh_tokens
                SET revoked_at = COALESCE(revoked_at, :revokedAt),
                    reuse_detected_at = COALESCE(reuse_detected_at, :reuseDetectedAt)
                WHERE family_id = :familyId
                """)
                .param("revokedAt", ts(revokedAt))
                .param("reuseDetectedAt", ts(reuseDetectedAt))
                .param("familyId", familyId)
                .update();
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
