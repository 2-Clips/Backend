package com.eclipse.verification;

import com.zaxxer.hikari.HikariDataSource;
import org.postgresql.PGConnection;
import org.springframework.jdbc.datasource.AbstractDataSource;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/** Hikari에서 빌린 논리 연결의 실제 checkout/close 경계를 기록한다. PID로 물리 연결을 식별한다. */
final class MeasuredDataSource extends AbstractDataSource {
    record Event(long nanos, String thread, String event, int pid, double waitMs, double holdMs) { }
    final HikariDataSource pool;
    final Queue<Event> events = new ConcurrentLinkedQueue<>();
    volatile Runnable afterSqlDelete;
    volatile Runnable afterCommit;
    MeasuredDataSource(HikariDataSource pool) { this.pool = pool; }
    @Override public Connection getConnection() throws SQLException {
        long start = System.nanoTime();
        try {
            Connection raw = pool.getConnection();
            long acquired = System.nanoTime();
            int pid = raw.unwrap(PGConnection.class).getBackendPID();
            event("BORROW", pid, (acquired-start)/1e6, 0);
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                try {
                    if (method.getName().equals("close")) {
                        raw.close(); event("RETURN", pid, 0, (System.nanoTime()-acquired)/1e6); return null;
                    }
                    if (method.getName().equals("commit") || method.getName().equals("rollback")) {
                        event(method.getName().toUpperCase(Locale.ROOT) + "_START", pid, 0, 0);
                        try {
                            Object result = method.invoke(raw, args);
                            event(method.getName().toUpperCase(Locale.ROOT) + "_OK", pid, 0, 0);
                            if(method.getName().equals("commit") && afterCommit!=null){var hook=afterCommit;afterCommit=null;hook.run();}
                            return result;
                        } catch (InvocationTargetException failure) {
                            event(method.getName().toUpperCase(Locale.ROOT) + "_FAIL", pid, 0, 0); throw failure.getCause();
                        }
                    }
                    Object result = method.invoke(raw, args);
                    if (method.getName().equals("prepareStatement") && args[0] instanceof String sql && result instanceof PreparedStatement statement) {
                        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class}, (p, m, a) -> {
                            try {
                                Object answer = m.invoke(statement, a);
                                if (m.getName().startsWith("execute")) {
                                    String kind = sql.stripLeading().split("\\s+", 2)[0].toUpperCase(Locale.ROOT);
                                    event("SQL_" + kind, pid, 0, 0);
                                    if (kind.equals("DELETE") && sql.contains("file_cleanup_task") && afterSqlDelete != null) afterSqlDelete.run();
                                }
                                return answer;
                            } catch (InvocationTargetException failure) { throw failure.getCause(); }
                        });
                    }
                    return result;
                } catch (InvocationTargetException failure) { throw failure.getCause(); }
            });
        } catch (SQLException failure) {
            event(failure instanceof SQLTransientConnectionException ? "ACQUIRE_TIMEOUT" : "ACQUIRE_ERROR", -1, (System.nanoTime()-start)/1e6, 0); throw failure;
        }
    }
    @Override public Connection getConnection(String user, String password) throws SQLException { return getConnection(); }
    void event(String event, int pid, double wait, double hold) { events.add(new Event(System.nanoTime(), Thread.currentThread().getName(), event, pid, wait, hold)); }
    int boundPid() {
        Object holder=org.springframework.transaction.support.TransactionSynchronizationManager.getResource(this);
        if(holder instanceof org.springframework.jdbc.datasource.ConnectionHolder bound) try { return bound.getConnection().unwrap(PGConnection.class).getBackendPID(); }
        catch(SQLException failure){throw new RuntimeException(failure);}
        return -1;
    }
    long count(String event) { return events.stream().filter(e -> e.event.equals(event)).count(); }
}
