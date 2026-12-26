package com.eclipse.verification;

import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

/** 내부 Barrier가 아닌 같은 외부 입력을 A/B/C에 제공한다. 이전 강제 경합 검증은 별도로 보존한다. */
@Tag("transaction-refactoring")
@Tag("refactor-performance")
@Timeout(value=25,unit=TimeUnit.MINUTES)
class RefactorPerformanceTest extends PostgresVerificationBase {
    enum Mode { A_LOCKED, B_GATE4, C_SPLIT }
    record Condition(String family,int pool,int requests,long put,int files,int reads,long delete,int jobs,int workers) { }
    static ExperimentMetrics metrics;
    @BeforeAll static void metrics() throws Exception {
        for(String selected:System.getProperty("refactor.modes","A_LOCKED,B_GATE4,C_SPLIT").split(","))Mode.valueOf(selected);
        metrics=new ExperimentMetrics();
        java.nio.file.Files.writeString(metrics.dir.resolve("modes.txt"),System.getProperty("refactor.modes","A_LOCKED,B_GATE4,C_SPLIT"));
        Map<String,String> sourceHashes=new TreeMap<>();
        try(var paths=java.nio.file.Files.walk(java.nio.file.Path.of("src/main/java"))){
            for(var path:paths.filter(java.nio.file.Files::isRegularFile).toList())sourceHashes.put(path.toString(),java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path))));
        }
        java.nio.file.Files.writeString(metrics.dir.resolve("source-state.json"),new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(sourceHashes));
        metrics.row("comparison-summary.csv","run","family","mode","repeat","pool","concurrency","put_ms","files","delete_ms","workers","kind","n","ok","failed","p50_ms","p95_ms","p99_ms","success_per_sec","window_sec","max_active_sampled","max_awaiting_sampled","acquire_timeouts","acquire_wait_p95_ms","hold_mean_ms","hold_p95_ms","hold_max_ms","connection_checkouts","tx_commits","sql_calls","io_events","io_with_bound_connection","storage_delete_failures","pending_before_recovery","orphan_before_recovery","missing_before_recovery","pending_final","orphan_final","missing_final");
        metrics.row("environment.csv","jdk",System.getProperty("java.runtime.version"),"os",System.getProperty("os.name"),System.getProperty("os.arch"),"cpus",Runtime.getRuntime().availableProcessors(),"hikari",java.nio.file.Path.of(com.zaxxer.hikari.HikariDataSource.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getFileName());
    }
    @Test void compareNaturalUploadMatrix() throws Exception {
        int[][] combos={{5,5},{10,10},{10,20},{10,50}};
        for(int repeat=1;repeat<=3;repeat++)for(long delay:new long[]{0,100,1000,3000})for(int[] c:combos)for(Mode mode:modeOrder(repeat))run(new Condition("matrix",c[0],c[1],delay,1,0,0,0,0),mode,repeat);
        // 같은 성공 입력에서 상태 관리 비용을 비교하기 위한 여유 풀 조건.
        for(int repeat=1;repeat<=3;repeat++)for(long delay:new long[]{0,1000})for(Mode mode:modeOrder(repeat))run(new Condition("headroom",10,5,delay,1,0,0,0,0),mode,repeat);
    }
    @Test void compareMixedReadWorkload() throws Exception {
        for(int repeat=1;repeat<=3;repeat++){
            run(new Condition("read-only",10,0,0,1,50,0,0,0),Mode.A_LOCKED,repeat);
            for(long delay:new long[]{0,100,1000,3000})for(Mode mode:modeOrder(repeat))run(new Condition("mixed",10,10,delay,1,50,0,0,0),mode,repeat);
        }
    }
    @Test void compareDeleteConnectionsAndReadLatency() throws Exception {
        for(int repeat=1;repeat<=3;repeat++){
            for(long delay:new long[]{0,1000,3000})for(Mode mode:new Mode[]{Mode.A_LOCKED,Mode.C_SPLIT})run(new Condition("delete",10,0,0,1,30,delay,6,2),mode,repeat);
            for(long delay:new long[]{1000,3000})for(Mode mode:new Mode[]{Mode.A_LOCKED,Mode.C_SPLIT})run(new Condition("delete-saturated",10,0,0,1,30,delay,10,10),mode,repeat);
        }
    }
    @Test void compareMultipleFiles() throws Exception {
        for(int repeat=1;repeat<=3;repeat++)for(Mode mode:modeOrder(repeat))run(new Condition("multiple",10,10,100,3,0,0,0,0),mode,repeat);
    }
    static List<Mode> modeOrder(int repeat) {
        List<Mode> modes=new ArrayList<>(List.of(Mode.values()));Collections.rotate(modes,repeat-1);return modes;
    }
    void run(Condition c,Mode mode,int repeat) throws Exception {
        String name=c.family+"-"+mode+"-p"+c.pool+"-n"+c.requests+"-u"+c.put+"-f"+c.files+"-d"+c.delete+"-w"+c.workers+"-r"+repeat;
        if(!Arrays.asList(System.getProperty("refactor.modes","A_LOCKED,B_GATE4,C_SPLIT").split(",")).contains(mode.name()))return;
        System.out.println("COMPARISON_START "+name);
        try(var h=new PgHarness(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword(),c.pool,"compare_"+UUID.randomUUID().toString().replace("-",""),true,true,mode==Mode.C_SPLIT)){
            long warming=System.nanoTime();var warm=h.seed();h.update(warm,1);h.read(warm);metrics.row("warmup.csv",name,(System.nanoTime()-warming)/1e6,h.pool.getHikariPoolMXBean().getTotalConnections());
            h.storage.deleteCalls.set(0);h.storage.deleteFailures.set(0);
            List<PgHarness.Seed> seeds=new ArrayList<>();for(int i=0;i<c.requests;i++)seeds.add(h.seed());var readSeed=c.reads>0?h.seed():null;
            h.storage.putDelayMs=c.put;h.storage.deleteDelayMs=c.delete;
            List<String> jobs=new ArrayList<>();for(int i=0;i<c.jobs;i++)jobs.add(h.task("queued-"+i));
            AdmissionGate gate=mode==Mode.B_GATE4?new AdmissionGate(4):null;
            Queue<ExperimentMetrics.Request> results=new ConcurrentLinkedQueue<>();AtomicInteger names=new AtomicInteger();
            ExecutorService uploads=Executors.newFixedThreadPool(Math.max(1,c.requests),r->new Thread(r,"upload-"+names.incrementAndGet()));
            ExecutorService readers=Executors.newFixedThreadPool(4,r->new Thread(r,"read-"+names.incrementAndGet()));
            ExecutorService workers=Executors.newFixedThreadPool(Math.max(1,c.workers),r->new Thread(r,"worker-"+names.incrementAndGet()));
            ScheduledExecutorService dispatch=Executors.newSingleThreadScheduledExecutor();var start=new CountDownLatch(1);
            List<Future<?>> futures=new ArrayList<>();List<CompletableFuture<Void>> reads=new ArrayList<>();
            h.ds.events.clear();long began=System.nanoTime();var sampler=metrics.new Sampler(h,name,began);
            try{
                for(int i=0;i<c.requests;i++){final int n=i;futures.add(uploads.submit(()->{PostgresIntegrationTest.await(start);measure(results,"upload",n,()->{if(gate==null)h.update(seeds.get(n),c.files);else gate.execute(()->h.update(seeds.get(n),c.files));});}));}
                if(c.workers==10){for(int i=0;i<jobs.size();i++){final int n=i;futures.add(workers.submit(()->{PostgresIntegrationTest.await(start);measure(results,"cleanup",n,()->h.cleanup.process(jobs.get(n)));}));}}
                else if(c.workers>0){for(int i=0;i<c.workers;i++){final int n=i;futures.add(workers.submit(()->{PostgresIntegrationTest.await(start);measure(results,"cleanup",n,h.worker::recover);}));}}
                for(int i=0;i<c.reads;i++){final int n=i;var done=new CompletableFuture<Void>();reads.add(done);dispatch.schedule(()->readers.submit(()->{try{measure(results,"read",n,()->h.read(readSeed));done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}}),i*100L,TimeUnit.MILLISECONDS);}
                start.countDown();long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(45);
                for(var f:futures)f.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);for(var f:reads)f.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
            }finally{
                sampler.close();dispatch.shutdownNow();uploads.shutdownNow();readers.shutdownNow();workers.shutdownNow();
                uploads.awaitTermination(5,TimeUnit.SECONDS);readers.awaitTermination(5,TimeUnit.SECONDS);workers.awaitTermination(5,TimeUnit.SECONDS);
            }
            double seconds=(System.nanoTime()-began)/1e9;var events=List.copyOf(h.ds.events);
            int pending=h.tasks(),deleteFailures=h.storage.deleteFailures.get();var refs=h.refs();var orphan=new HashSet<>(h.storage.objects);orphan.removeAll(refs);var missing=new HashSet<>(refs);missing.removeAll(h.storage.objects);
            h.storage.deleteDelayMs=0;
            if(h.split)h.jdbc.update("update file_cleanup_task set verify_until=clock_timestamp()-interval '1 second',next_attempt_at=clock_timestamp()-interval '1 second',lease_until=case when state in ('UPLOADING','PROCESSING') then clock_timestamp()-interval '1 second' else lease_until end");
            for(int i=0;i<4&&h.tasks()>0;i++)h.drain();
            var finalOrphan=new HashSet<>(h.storage.objects);finalOrphan.removeAll(h.refs());var finalMissing=new HashSet<>(h.refs());finalMissing.removeAll(h.storage.objects);
            for(var e:events)metrics.row("connections.csv",name,e.nanos(),e.thread(),e.event(),e.pid(),e.waitMs(),e.holdMs());
            for(var r:results)metrics.row("requests.csv",name,r.kind(),r.number(),r.success(),r.error(),r.durationMs());
            var waits=events.stream().filter(e->e.event().equals("BORROW")).map(MeasuredDataSource.Event::waitMs).toList();var holds=events.stream().filter(e->e.event().equals("RETURN")).map(MeasuredDataSource.Event::holdMs).toList();
            long timeouts=events.stream().filter(e->e.event().equals("ACQUIRE_TIMEOUT")).count(),io=events.stream().filter(e->e.event().equals("PUT_START")||e.event().equals("DELETE_START")).count(),bound=events.stream().filter(e->(e.event().equals("PUT_START")||e.event().equals("DELETE_START"))&&e.pid()>=0).count();
            for(String kind:List.of("upload","read","cleanup")){
                var rows=results.stream().filter(r->r.kind().equals(kind)).toList();if(rows.isEmpty())continue;var times=rows.stream().map(ExperimentMetrics.Request::durationMs).toList();long ok=rows.stream().filter(ExperimentMetrics.Request::success).count();
                metrics.row("comparison-summary.csv",name,c.family,mode,repeat,c.pool,c.requests,c.put,c.files,c.delete,c.workers,kind,rows.size(),ok,rows.size()-ok,ExperimentMetrics.percentile(times,.5),ExperimentMetrics.percentile(times,.95),ExperimentMetrics.percentile(times,.99),ok/seconds,seconds,sampler.maxActive,sampler.maxWaiting,timeouts,ExperimentMetrics.percentile(waits,.95),holds.stream().mapToDouble(Double::doubleValue).average().orElse(0),ExperimentMetrics.percentile(holds,.95),holds.stream().mapToDouble(Double::doubleValue).max().orElse(0),waits.size(),events.stream().filter(e->e.event().equals("COMMIT_OK")).count(),events.stream().filter(e->e.event().startsWith("SQL_")).count(),io,bound,deleteFailures,pending,orphan.size(),missing.size(),h.tasks(),finalOrphan.size(),finalMissing.size());
            }
            if(mode==Mode.C_SPLIT)assertEquals(0,bound,"외부 I/O가 실제 DB 연결을 보유하면 안 됨");
            assertTrue(missing.isEmpty(),name);assertEquals(0,h.tasks(),name);assertTrue(finalOrphan.isEmpty(),name);assertTrue(finalMissing.isEmpty(),name);
            System.out.println("COMPARISON_DONE "+name+" ok="+results.stream().filter(ExperimentMetrics.Request::success).count()+" failed="+results.stream().filter(r->!r.success()).count()+" timeouts="+timeouts+" io_bound="+bound+"/"+io+" pending_before="+pending);
        }catch(Exception|AssertionError failure){metrics.row("failed-comparisons.csv",name,failure.getClass().getSimpleName());throw failure;}
    }
    static void measure(Queue<ExperimentMetrics.Request> results,String kind,int number,Runnable action) {
        long start=System.nanoTime();boolean ok=false;String error="";
        try{action.run();ok=true;}catch(Exception failure){error="ADMISSION_TIMEOUT".equals(failure.getMessage())?"ADMISSION_TIMEOUT":failure.getClass().getSimpleName();}
        finally{results.add(new ExperimentMetrics.Request(kind,number,ok,error,(System.nanoTime()-start)/1e6));}
    }

}
