package com.upiengine.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.upiengine.ledger.support.PostgresIntegrationTest;

class DbTimeoutConfigIT extends PostgresIntegrationTest {

    @Autowired
    private javax.sql.DataSource dataSource;

    @Test
    void connectionInitSqlSetsLockAndStatementTimeouts() throws Exception {
        try (var conn = dataSource.getConnection();
             var st = conn.createStatement()) {
            try (var rs = st.executeQuery("SHOW lock_timeout")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("2s");
            }
            try (var rs = st.executeQuery("SHOW statement_timeout")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("10s");
            }
        }
    }
}
