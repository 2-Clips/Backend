package com.eclipse.verification;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.sql.*;

final class ExperimentMetrics {
    record Request(String kind,int number,boolean success,String error,double durationMs) { }
    final Path dir;
    ExperimentMetrics(){
        dir=Path.of(System.getProperty("verification.output"),"metrics","run-"+Instant.now().toString().replace(":","-"));
        try{Files.createDirectories(dir);}catch(java.io.IOException failure){throw new RuntimeException(failure);}
        row("summary.csv","run","family","repeat","pool","concurrency","put_ms","files","delete_ms","gate","kind","n","ok","failed","p50_ms","p95_ms","p99_ms","throughput_per_sec","max_active","max_waiting","acquire_timeouts","wait_p95_ms","hold_p95_ms","hold_max_ms","max_idle_in_transaction","max_locks","storage_delete_calls","storage_delete_failures","pending_before_recovery","orphan_before_recovery","missing_before_recovery","pending_final","orphan_final","missing_final");
        row("requests.csv","run","kind","number","success","error_class","duration_ms");
        row("connections.csv","run","nanos","thread","event","backend_pid","wait_ms","hold_ms");
        row("pool-samples.csv","run","elapsed_ms","active","idle","total","awaiting","idle_in_transaction","locks");
        row("pg-activity.csv","run","elapsed_ms","pid","state","wait_event_type","wait_event","transaction_age_ms");
        row("pg-locks.csv","run","elapsed_ms","pid","locktype","mode","granted");
        System.out.println("METRICS_DIR "+dir.toAbsolutePath());
    }
    synchronized void row(String name,Object...values){
        String line=Arrays.stream(values).map(v->"\""+String.valueOf(v).replace("\"","\"\"").replace("\n"," ").replace("\r"," ")+"\"").collect(java.util.stream.Collectors.joining(","))+"\n";
        try{Files.writeString(dir.resolve(name),line,StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);}catch(java.io.IOException failure){throw new RuntimeException(failure);}
    }
    static double percentile(List<Double> values,double fraction){if(values.isEmpty())return 0;var sorted=values.stream().sorted().toList();return sorted.get(Math.max(0,(int)Math.ceil(fraction*sorted.size())-1));}
    final class Sampler implements AutoCloseable {
        final ScheduledExecutorService scheduler=Executors.newSingleThreadScheduledExecutor();
        final AtomicInteger maxActive=new AtomicInteger(),maxWaiting=new AtomicInteger(),maxIdleTx=new AtomicInteger(),maxLocks=new AtomicInteger();
        final Connection connection;
        Sampler(PgHarness h,String run,long started) throws SQLException {
            connection=h.monitor.getDataSource().getConnection();
            scheduler.scheduleWithFixedDelay(()->{
                try{
                    var mx=h.pool.getHikariPoolMXBean();int active=mx.getActiveConnections(),waiting=mx.getThreadsAwaitingConnection();
                    maxActive.accumulateAndGet(active,Math::max);maxWaiting.accumulateAndGet(waiting,Math::max);double elapsed=(System.nanoTime()-started)/1e6;
                    int idleTx=0,locks=0;
                    try(var statement=connection.prepareStatement("select pid,state,coalesce(wait_event_type,''),coalesce(wait_event,''),coalesce(extract(epoch from(clock_timestamp()-xact_start))*1000,0) from pg_stat_activity where application_name=?")){
                        statement.setString(1,h.schema);try(var rs=statement.executeQuery()){while(rs.next()){
                            if("idle in transaction".equals(rs.getString(2)))idleTx++;
                            row("pg-activity.csv",run,elapsed,rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getDouble(5));
                        }}
                    }
                    try(var statement=connection.prepareStatement("select l.pid,l.locktype,l.mode,l.granted from pg_locks l join pg_stat_activity a on a.pid=l.pid where a.application_name=?")){
                        statement.setString(1,h.schema);try(var rs=statement.executeQuery()){while(rs.next()){
                            locks++;row("pg-locks.csv",run,elapsed,rs.getInt(1),rs.getString(2),rs.getString(3),rs.getBoolean(4));
                        }}
                    }
                    maxIdleTx.accumulateAndGet(idleTx,Math::max);maxLocks.accumulateAndGet(locks,Math::max);
                    row("pool-samples.csv",run,elapsed,active,mx.getIdleConnections(),mx.getTotalConnections(),waiting,idleTx,locks);
                }catch(Exception failure){row("sampling-errors.csv",run,failure.getClass().getSimpleName());}
            },0,100,TimeUnit.MILLISECONDS);
        }
        @Override public void close(){scheduler.shutdown();try{if(!scheduler.awaitTermination(5,TimeUnit.SECONDS))scheduler.shutdownNow();connection.close();}catch(Exception failure){throw new RuntimeException(failure);}}
    }
}
