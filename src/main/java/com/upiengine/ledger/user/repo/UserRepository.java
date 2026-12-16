package com.upiengine.ledger.user.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.upiengine.ledger.user.domain.User;
import com.upiengine.ledger.user.domain.UserStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {
    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<User> MAPPER = new RowMapper<>() {
        @Override
        public User mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new User(
                    rs.getObject("id", UUID.class),
                    rs.getString("email"),
                    rs.getString("password_hash"),
                    UserStatus.valueOf(rs.getString("status")),
                    rs.getInt("failed_logins"),
                    rs.getTimestamp("locked_until") == null ? null : rs.getTimestamp("locked_until").toInstant(),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant(),
                    rs.getLong("version"));
        }
    };

    public Optional<User> findByEmail(String email) {
        return jdbc.sql("SELECT * FROM ledger.users WHERE lower(email)=lower(:email)")
                .param("email", email)
                .query(MAPPER)
                .optional();
    }

    public Optional<User> findById(UUID id) {
        return jdbc.sql("SELECT * FROM ledger.users WHERE id=:id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }

    public void insert(User user) {
        jdbc.sql("""
                INSERT INTO ledger.users (id,email,password_hash,status,failed_logins,locked_until,created_at,updated_at,version)
                VALUES (:id,:email,:passwordHash,:status,:failedLogins,:lockedUntil,:createdAt,:updatedAt,:version)
                """)
                .param("id", user.id())
                .param("email", user.email())
                .param("passwordHash", user.passwordHash())
                .param("status", user.status().name())
                .param("failedLogins", user.failedLogins())
                .param("lockedUntil", ts(user.lockedUntil()))
                .param("createdAt", ts(user.createdAt()))
                .param("updatedAt", ts(user.updatedAt()))
                .param("version", user.version())
                .update();
    }

    public void assignRole(UUID userId, String roleName, Instant grantedAt) {
        Integer roleId = jdbc.sql("SELECT id FROM ledger.roles WHERE name=:name")
                .param("name", roleName)
                .query(Integer.class)
                .single();
        jdbc.sql("""
                INSERT INTO ledger.user_roles (user_id, role_id, granted_at)
                VALUES (:userId,:roleId,:grantedAt)
                ON CONFLICT DO NOTHING
                """)
                .param("userId", userId)
                .param("roleId", roleId)
                .param("grantedAt", ts(grantedAt))
                .update();
    }

    public List<String> findRoleNames(UUID userId) {
        return jdbc.sql("""
                SELECT r.name FROM ledger.roles r
                JOIN ledger.user_roles ur ON ur.role_id = r.id
                WHERE ur.user_id = :userId
                ORDER BY r.name
                """)
                .param("userId", userId)
                .query(String.class)
                .list();
    }

    public void recordFailedLogin(UUID userId, int maxFailures, Instant now, Instant lockedUntil) {
        jdbc.sql("""
                UPDATE ledger.users
                SET failed_logins = failed_logins + 1,
                    status = CASE WHEN failed_logins + 1 >= :maxFailures THEN 'LOCKED' ELSE status END,
                    locked_until = CASE WHEN failed_logins + 1 >= :maxFailures THEN :lockedUntil ELSE locked_until END,
                    updated_at = :now,
                    version = version + 1
                WHERE id = :id
                """)
                .param("maxFailures", maxFailures)
                .param("lockedUntil", ts(lockedUntil))
                .param("now", ts(now))
                .param("id", userId)
                .update();
    }

    public void resetFailures(UUID userId, Instant now) {
        jdbc.sql("""
                UPDATE ledger.users
                SET failed_logins = 0,
                    status = CASE WHEN status = 'LOCKED' THEN 'ACTIVE' ELSE status END,
                    locked_until = NULL,
                    updated_at = :now,
                    version = version + 1
                WHERE id = :id
                """)
                .param("now", ts(now))
                .param("id", userId)
                .update();
    }

    public void unlockIfExpired(UUID userId, Instant now) {
        jdbc.sql("""
                UPDATE ledger.users
                SET status = 'ACTIVE', failed_logins = 0, locked_until = NULL, updated_at = :now, version = version + 1
                WHERE id = :id AND status = 'LOCKED' AND locked_until IS NOT NULL AND locked_until <= :now
                """)
                .param("now", ts(now))
                .param("id", userId)
                .update();
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
