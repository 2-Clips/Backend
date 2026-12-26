package com.eclipse.verification;

import com.zaxxer.hikari.HikariDataSource;
import org.postgresql.PGConnection;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/** 파일 I/O의 트랜잭션 경계 확인과 실제 커밋·삭제 직후 장애 주입을 위한 테스트 전용 DataSource. */
final class TransactionTrackingDataSource extends AbstractDataSource {
    record Event(String event, int pid) { }

    private final HikariDataSource pool;
    final Queue<Event> events = new ConcurrentLinkedQueue<>();
    volatile Runnable afterSqlDelete;
    volatile Runnable afterCommit;

    TransactionTrackingDataSource(HikariDataSource pool) {
        this.pool = pool;
    }

    @Override
    public Connection getConnection() throws SQLException {
        Connection raw = pool.getConnection();
        int pid = raw.unwrap(PGConnection.class).getBackendPID();
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
            try {
                String name = method.getName();
                if (name.equals("commit") || name.equals("rollback")) {
                    try {
                        Object result = method.invoke(raw, args);
                        event(name.toUpperCase(Locale.ROOT) + "_OK", pid);
                        if (name.equals("commit") && afterCommit != null) {
                            var hook = afterCommit;
                            afterCommit = null;
                            hook.run();
                        }
                        return result;
                    } catch (InvocationTargetException failure) {
                        event(name.toUpperCase(Locale.ROOT) + "_FAIL", pid);
                        throw failure.getCause();
                    }
                }
                Object result = method.invoke(raw, args);
                if (name.equals("prepareStatement") && args[0] instanceof String sql && result instanceof PreparedStatement statement) {
                    return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class}, (p, m, a) -> {
                        try {
                            Object answer = m.invoke(statement, a);
                            if (m.getName().startsWith("execute") && sql.stripLeading().toUpperCase(Locale.ROOT).startsWith("DELETE")
                                    && sql.contains("file_cleanup_task") && afterSqlDelete != null) {
                                afterSqlDelete.run();
                            }
                            return answer;
                        } catch (InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                    });
                }
                return result;
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        });
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return getConnection();
    }

    void event(String name, int pid) {
        events.add(new Event(name, pid));
    }

    int boundPid() {
        Object holder = TransactionSynchronizationManager.getResource(this);
        if (holder instanceof ConnectionHolder bound) {
            try {
                return bound.getConnection().unwrap(PGConnection.class).getBackendPID();
            } catch (SQLException failure) {
                throw new RuntimeException(failure);
            }
        }
        return -1;
    }

    long count(String name) {
        return events.stream().filter(event -> event.event().equals(name)).count();
    }
}
