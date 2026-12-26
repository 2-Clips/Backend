package com.eclipse.verification;

import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

@Tag("pool-experiment")
@Timeout(value=15,unit=TimeUnit.MINUTES)
class PoolExperimentTest extends PostgresVerificationBase {
    static ExperimentMetrics metrics;
    @BeforeAll static void metrics() throws Exception {metrics=new ExperimentMetrics();metrics.row("environment.csv","jdk",System.getProperty("java.runtime.version"),"os",System.getProperty("os.name"),System.getProperty("os.arch"),"processors",Runtime.getRuntime().availableProcessors(),"hikari",java.nio.file.Path.of(com.zaxxer.hikari.HikariDataSource.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getFileName().toString());}
    record Condition(String family,int pool,int requests,long put,int files,int reads,int gate,boolean forced,long delete,int jobs,boolean failDelete) { }
    @Test void forcedRequiresNewExhaustionAndPoolSizeComparison() throws Exception {
        int[][] cases={{5,5},{10,5},{10,10},{10,20},{11,10},{20,10}};
        for(int repeat=1;repeat<=3;repeat++)for(int[] config:cases)run(new Condition("forced",config[0],config[1],100,1,0,0,true,0,0,false),repeat);
    }
    @Test void naturalUploadDelayAndFileCountMatrix() throws Exception {
        long[][] cases={{0,1,1},{0,10,1},{100,5,1},{500,5,1},{1000,1,1},{1000,5,1},{1000,10,1},{1000,20,1},{1000,50,1},{3000,5,1},{3000,10,1},{500,5,3}};
        for(int repeat=1;repeat<=3;repeat++)for(long[] c:cases)run(new Condition("upload",10,(int)c[1],c[0],(int)c[2],0,0,false,0,0,false),repeat);
    }
    @Test void readInterferenceWithIdenticalReadInput() throws Exception {
        for(int repeat=1;repeat<=3;repeat++){
            run(new Condition("read",10,0,0,1,50,0,false,0,0,false),repeat);
            for(long delay:new long[]{0,1000,3000})run(new Condition("read",10,10,delay,1,50,0,false,0,0,false),repeat);
        }
    }
    @Test void cleanupDelayAndBacklogImpact() throws Exception {
        for(int repeat=1;repeat<=3;repeat++){
            for(long delay:new long[]{0,1000,3000})run(new Condition("delete",10,0,0,1,30,0,false,delay,6,false),repeat);
            run(new Condition("delete-failure",10,0,0,1,30,0,false,100,12,true),repeat);
            run(new Condition("delete-saturated",10,0,0,1,30,0,false,1000,10,false),repeat);
            run(new Condition("delete-saturated",10,0,0,1,30,0,false,3000,10,false),repeat);
        }
    }
    @Test void admissionGateComparedWithUnchangedProduct() throws Exception {
        for(int repeat=1;repeat<=3;repeat++){
            run(new Condition("gate",10,20,1000,1,0,0,false,0,0,false),repeat);
            run(new Condition("gate",10,20,1000,1,0,4,false,0,0,false),repeat);
            run(new Condition("gate-read",10,10,3000,1,50,0,false,0,0,false),repeat);
            run(new Condition("gate-read",10,10,3000,1,50,4,false,0,0,false),repeat);
        }
    }
    void run(Condition c,int repeat) throws Exception {
        String run=c.family+"-p"+c.pool+"-n"+c.requests+"-u"+c.put+"-f"+c.files+"-d"+c.delete+"-g"+c.gate+"-r"+repeat;
        System.out.println("EXPERIMENT_START "+run);
        try(var h=harness(c.pool)){
            if(repeat==1)metrics.row("environment.csv",run,"postgres",h.monitor.queryForObject("show server_version",String.class),"max_connections",h.monitor.queryForObject("show max_connections",String.class));
            long warmStarted=System.nanoTime();
            var warmSeed=h.seed();h.update(warmSeed,1);h.read(warmSeed);
            metrics.row("warmup.csv",run,"service_ms",(System.nanoTime()-warmStarted)/1e6,"pool_total",h.pool.getHikariPoolMXBean().getTotalConnections());
            h.storage.deleteCalls.set(0);h.storage.deleteFailures.set(0);h.storage.maxDeleting.set(0);
            List<PgHarness.Seed> seeds=new ArrayList<>();for(int i=0;i<c.requests;i++)seeds.add(h.seed());
            PgHarness.Seed readSeed=c.reads>0?h.seed():null;
            h.storage.putDelayMs=c.put;h.storage.deleteDelayMs=c.delete;h.storage.failDelete=c.failDelete;
            List<String> jobs=new ArrayList<>();for(int i=0;i<c.jobs;i++)jobs.add(h.task("backlog-"+i));
            AtomicInteger arrivals=new AtomicInteger();Set<Integer> barrierPids=ConcurrentHashMap.newKeySet();
            int parties=Math.min(c.pool,c.requests);
            CyclicBarrier barrier=new CyclicBarrier(Math.max(1,parties),()->{
                assertEquals(parties,barrierPids.size());assertEquals(parties,h.pool.getHikariPoolMXBean().getActiveConnections());
                metrics.row("forced-barriers.csv",run,parties,barrierPids.toString(),h.pool.getHikariPoolMXBean().getActiveConnections());
            });
            if(c.forced)h.afterFind=post->{if(Thread.currentThread().getName().startsWith("upload-")&&arrivals.incrementAndGet()<=parties){barrierPids.add(h.pid());PostgresIntegrationTest.barrier(barrier);}};
            AdmissionGate gate=c.gate>0?new AdmissionGate(c.gate):null;
            Queue<ExperimentMetrics.Request> results=new ConcurrentLinkedQueue<>();
            AtomicInteger names=new AtomicInteger();ExecutorService uploads=Executors.newFixedThreadPool(Math.max(1,c.requests),r->new Thread(r,"upload-"+names.incrementAndGet()));
            ExecutorService readers=Executors.newFixedThreadPool(4,r->new Thread(r,"read-"+names.incrementAndGet()));
            ExecutorService workers=Executors.newFixedThreadPool(c.family.equals("delete-saturated")?10:2,r->new Thread(r,"worker-"+names.incrementAndGet()));
            ScheduledExecutorService dispatch=Executors.newSingleThreadScheduledExecutor();
            List<Future<?>> futures=new ArrayList<>();List<CompletableFuture<Void>> reads=new ArrayList<>();CountDownLatch start=new CountDownLatch(1);
            h.ds.events.clear();long began=System.nanoTime();
            var sampler=metrics.new Sampler(h,run,began);
            try{
                for(int i=0;i<c.requests;i++){final int n=i;futures.add(uploads.submit(()->{PostgresIntegrationTest.await(start);measure(results,"upload",n,()->{if(gate==null)h.update(seeds.get(n),c.files);else gate.execute(()->h.update(seeds.get(n),c.files));});}));}
                if(c.jobs>0){
                    if(c.family.equals("delete-saturated"))for(int i=0;i<jobs.size();i++){final int n=i;futures.add(workers.submit(()->{PostgresIntegrationTest.await(start);measure(results,"cleanup",n,()->h.cleanup.process(jobs.get(n)));}));}
                    else for(int i=0;i<2;i++){final int n=i;futures.add(workers.submit(()->{PostgresIntegrationTest.await(start);measure(results,"cleanup",n,h.worker::recover);}));}
                }
                for(int i=0;i<c.reads;i++){final int n=i;var completion=new CompletableFuture<Void>();reads.add(completion);
                    dispatch.schedule(()->readers.submit(()->{try{measure(results,"read",n,()->h.read(readSeed));completion.complete(null);}catch(Throwable failure){completion.completeExceptionally(failure);}}),i*100L,TimeUnit.MILLISECONDS);
                }
                start.countDown();long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(40);
                for(var f:futures)f.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
                for(var f:reads)f.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
            }finally{
                sampler.close();dispatch.shutdownNow();uploads.shutdownNow();readers.shutdownNow();workers.shutdownNow();
                uploads.awaitTermination(5,TimeUnit.SECONDS);readers.awaitTermination(5,TimeUnit.SECONDS);workers.awaitTermination(5,TimeUnit.SECONDS);
            }
            double seconds=(System.nanoTime()-began)/1e9;
            List<MeasuredDataSource.Event> events=List.copyOf(h.ds.events);h.afterFind=null;
            int deleteCalls=h.storage.deleteCalls.get(),deleteFailures=h.storage.deleteFailures.get();
            int pendingBefore=h.tasks();Set<String> refs=h.refs();Set<String> orphan=new HashSet<>(h.storage.objects);orphan.removeAll(refs);Set<String> missing=new HashSet<>(refs);missing.removeAll(h.storage.objects);
            h.storage.failDelete=false;h.storage.deleteDelayMs=0;for(int i=0;i<3&&h.tasks()>0;i++)h.drain();
            Set<String> orphanFinal=new HashSet<>(h.storage.objects);orphanFinal.removeAll(h.refs());Set<String> missingFinal=new HashSet<>(h.refs());missingFinal.removeAll(h.storage.objects);
            for(var e:events)metrics.row("connections.csv",run,e.nanos(),e.thread(),e.event(),e.pid(),e.waitMs(),e.holdMs());
            for(var r:results)metrics.row("requests.csv",run,r.kind(),r.number(),r.success(),r.error(),r.durationMs());
            List<Double> waits=events.stream().filter(e->e.event().equals("BORROW")).map(MeasuredDataSource.Event::waitMs).toList();
            List<Double> holds=events.stream().filter(e->e.event().equals("RETURN")).map(MeasuredDataSource.Event::holdMs).toList();
            for(String kind:List.of("upload","read","cleanup")){
                var rows=results.stream().filter(r->r.kind().equals(kind)).toList();if(rows.isEmpty())continue;
                List<Double> times=rows.stream().map(ExperimentMetrics.Request::durationMs).toList();long ok=rows.stream().filter(ExperimentMetrics.Request::success).count();
                metrics.row("summary.csv",run,c.family,repeat,c.pool,c.requests,c.put,c.files,c.delete,c.gate,kind,rows.size(),ok,rows.size()-ok,
                        ExperimentMetrics.percentile(times,.5),ExperimentMetrics.percentile(times,.95),ExperimentMetrics.percentile(times,.99),ok/seconds,
                        sampler.maxActive,sampler.maxWaiting,events.stream().filter(e->e.event().equals("ACQUIRE_TIMEOUT")).count(),ExperimentMetrics.percentile(waits,.95),
                        ExperimentMetrics.percentile(holds,.95),holds.stream().mapToDouble(Double::doubleValue).max().orElse(0),sampler.maxIdleTx,sampler.maxLocks,deleteCalls,deleteFailures,pendingBefore,orphan.size(),missing.size(),h.tasks(),orphanFinal.size(),missingFinal.size());
            }
            if(c.forced && c.requests>=c.pool) assertTrue(events.stream().anyMatch(e->e.event().equals("ACQUIRE_TIMEOUT")),"강제 고갈이 재현되어야 함 "+run);
            if(c.forced && c.pool>c.requests) assertEquals(c.requests,results.stream().filter(r->r.kind().equals("upload")&&r.success()).count());
            if(c.gate>0) assertEquals(c.requests,results.stream().filter(r->r.kind().equals("upload")&&r.success()).count(),"진입 제한 요청 성공 "+run);
            assertEquals(0,missing.size(),"missing before recovery "+run);assertEquals(0,h.tasks(),"pending "+run);assertTrue(orphanFinal.isEmpty(),"orphan "+run);assertTrue(missingFinal.isEmpty(),"missing "+run);
            System.out.println("EXPERIMENT_DONE "+run+" successes="+results.stream().filter(ExperimentMetrics.Request::success).count()+" failures="+results.stream().filter(r->!r.success()).count()+" max_active="+sampler.maxActive+" max_waiting="+sampler.maxWaiting+" acquisition_errors="+events.stream().filter(e->e.event().equals("ACQUIRE_TIMEOUT")).count());
        }catch(Exception|AssertionError failure){metrics.row("failed-experiments.csv",run,failure.getClass().getSimpleName());throw failure;}
    }
    static void measure(Queue<ExperimentMetrics.Request> results,String kind,int n,Runnable action){
        long start=System.nanoTime();boolean success=false;String error="";
        try{action.run();success=true;}catch(Exception failure){error=failure.getClass().getSimpleName();}
        finally{results.add(new ExperimentMetrics.Request(kind,n,success,error,(System.nanoTime()-start)/1e6));}
    }
}
