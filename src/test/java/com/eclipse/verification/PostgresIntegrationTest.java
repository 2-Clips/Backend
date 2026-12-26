package com.eclipse.verification;

import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.file.FileCleanupWorker;
import com.eclipse.domain.post.dto.PostUpdateDto;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class PostgresIntegrationTest extends PostgresVerificationBase {
    @Test void measuredConnectionLifecycleIncludesIoAndCompletionNestedTransaction() throws Exception {
        try(var h=harness(3)) {
            var seed=h.seed();h.ds.events.clear();h.storage.putDelayMs=100;h.storage.deleteDelayMs=100;
            h.tx().executeWithoutResult(status->{
                h.ds.event("TX_BODY_ENTER",h.ds.boundPid(),0,0);
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization(){
                    @Override public void beforeCommit(boolean readOnly){h.ds.event("BEFORE_COMMIT",h.ds.boundPid(),0,0);}
                    @Override public void afterCommit(){h.ds.event("AFTER_COMMIT",h.ds.boundPid(),0,0);}
                    @Override public void afterCompletion(int code){h.ds.event("AFTER_COMPLETION_"+code,h.ds.boundPid(),0,0);}
                });
                h.update(seed,1);
            });
            var events=List.copyOf(h.ds.events);
            var put=events.stream().filter(e->e.event().equals("PUT_START")).findFirst().orElseThrow();
            var delete=events.stream().filter(e->e.event().equals("DELETE_START")).findFirst().orElseThrow();
            assertTrue(put.pid()>0);assertTrue(delete.pid()>0);assertNotEquals(put.pid(),delete.pid());
            var completion=events.stream().filter(e->e.event().equals("AFTER_COMPLETION_0")).findFirst().orElseThrow();
            var outerReturn=events.stream().filter(e->e.event().equals("RETURN")&&e.pid()==put.pid()&&e.nanos()>completion.nanos()).findFirst().orElseThrow();
            assertTrue(events.stream().anyMatch(e->e.event().equals("BORROW")&&e.nanos()>completion.nanos()&&e.nanos()<outerReturn.nanos()&&e.pid()!=put.pid()));
            Path out=Path.of(System.getProperty("verification.output"),"metrics","lifecycle-"+UUID.randomUUID()+".csv");
            StringBuilder csv=new StringBuilder("nanos,thread,event,pid,wait_ms,hold_ms\n");
            for(var e:events)csv.append(e.nanos()).append(',').append(e.thread()).append(',').append(e.event()).append(',').append(e.pid()).append(',').append(e.waitMs()).append(',').append(e.holdMs()).append('\n');
            Files.writeString(out,csv);
            System.out.println("PG_LIFECYCLE put_pid="+put.pid()+" delete_pid="+delete.pid()+" callback_extra_connection=true trace="+out.getFileName());
        }
    }
    @Test void experimentalAdmissionKeepsCompensationAndOwnershipProtocol() {
        try(var h=harness(10)){
            var gate=new AdmissionGate(4);var seed=h.seed();h.storage.failPut=true;
            assertThrows(RuntimeException.class,()->gate.execute(()->h.update(seed,1)));
            assertEquals(Set.of(seed.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
            h.storage.failPut=false;gate.execute(()->h.update(seed,1));assertEquals(h.refs(),h.storage.objects);
            h.storage.failDelete=true;gate.execute(()->h.update(seed,1));assertEquals(1,h.tasks());
            h.storage.failDelete=false;h.drain();assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
        }
    }
    @Test void independentJournalSurvivesOuterRollback() {
        try (var h = harness(10)) {
            var seed = h.seed(); h.storage.failDelete = true;
            AtomicReference<String> id = new AtomicReference<>();
            assertThrows(RuntimeException.class, () -> h.tx().executeWithoutResult(status -> {
                h.em.find(Post.class, seed.postId()).setTitle("rolled back"); h.em.flush();
                String key="post_images/"+UUID.randomUUID()+"/new";
                id.set(h.cleanup.prepareUpload(key)); h.storage.uploadFile(key,new byte[]{1},"image/png").join();
                throw new IllegalStateException("OUTER_ROLLBACK");
            }));
            assertEquals("original",h.posts.findById(seed.postId()).orElseThrow().getTitle());
            assertEquals(1,h.tasks()); assertEquals(id.get(), h.jdbc.queryForObject("select id from file_cleanup_task",String.class));
            assertEquals(2,h.storage.objects.size());
            h.storage.failDelete=false; h.drain(); assertEquals(h.refs(),h.storage.objects); assertEquals(0,h.tasks());
            System.out.println("PG_INDEPENDENT_JOURNAL rollback preserved journal; retry refs=objects tasks=0");
        }
    }
    @Test void jdbcAndJpaUseSamePhysicalTransaction() {
        try(var h=harness(10)) {
            var seed=h.seed();
            h.tx().executeWithoutResult(status -> {
                int jdbcPid=h.pid(); Number jpaPid=(Number)h.em.createNativeQuery("select pg_backend_pid()").getSingleResult();
                assertEquals(jdbcPid,jpaPid.intValue());
                h.em.find(Post.class,seed.postId()).setTitle("rollback");h.em.flush();
                h.jdbc.update("update post set caption='rollback' where id=?",seed.postId());status.setRollbackOnly();
                System.out.println("PG_SHARED_TX jdbc_pid="+jdbcPid+" jpa_pid="+jpaPid);
            });
            var post=h.posts.findById(seed.postId()).orElseThrow(); assertEquals("original",post.getTitle()); assertNull(post.getCaption());
        }
    }
    @Test void successfulCommitAdoptsUploadAndRetiresOldFile() {
        try(var h=harness(10)) {
            var seed=h.seed(); h.update(seed,1);assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
            assertFalse(h.storage.objects.contains(seed.url())); assertTrue(h.ds.count("COMMIT_OK")>0);
        }
    }
    @Test void postgresFlushFailurePreservesPreviousReferences() {
        try(var h=harness(10)) {
            var seed=h.seed();h.ds.events.clear();
            assertThrows(RuntimeException.class,()->h.update(seed,1,PostUpdateDto.builder().title("x".repeat(101)).build()));
            h.drain(); assertEquals(Set.of(seed.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
            assertEquals(0,h.ds.count("COMMIT_FAIL"));
            System.out.println("PG_FLUSH_FAILURE commit_fail=0 refs=objects tasks=0");
        }
    }
    @Test void deferredConstraintFailsAtRealCommitAfterSuccessfulFlush() {
        try(var h=harness(10)) {
            var seed=h.seed();
            h.jdbc.execute("create table commit_guard(id bigint primary key)"); h.jdbc.update("insert into commit_guard values(1)");
            h.jdbc.execute("alter table post add column guard_id bigint default 1");
            h.jdbc.execute("alter table post add constraint deferred_guard foreign key(guard_id) references commit_guard(id) deferrable initially deferred");
            h.ds.events.clear(); AtomicBoolean flushed=new AtomicBoolean();
            RuntimeException failure=assertThrows(RuntimeException.class,()->h.tx().executeWithoutResult(status->{
                h.update(seed,1); h.jdbc.update("update post set guard_id=2 where id=?",seed.postId());h.em.flush();flushed.set(true);
            }));
            assertTrue(flushed.get()); assertTrue(h.ds.count("COMMIT_FAIL")>0);
            h.drain();assertEquals(Set.of(seed.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
            System.out.println("PG_DEFERRED_COMMIT_FAILURE flushed=true commit_fail="+h.ds.count("COMMIT_FAIL")+" type="+failure.getClass().getSimpleName());
        }
    }
    @Test void skipLockedUsesIndependentConnectionsAndProcessesOtherRows() throws Exception {
        try(var h=harness(10)) {
            String locked=h.task("locked"),free=h.task("free");
            var entered=new CountDownLatch(1);var release=new CountDownLatch(1);AtomicInteger pidA=new AtomicInteger();
            var executor=Executors.newFixedThreadPool(2);
            try {
                var a=executor.submit(()->h.tx().executeWithoutResult(status->{
                    pidA.set(h.pid());h.jdbc.queryForList("select * from file_cleanup_task where id=? for update",locked);entered.countDown();await(release);
                }));
                assertTrue(entered.await(5,TimeUnit.SECONDS)); h.ds.events.clear();
                var b=executor.submit(h.worker::recover);b.get(3,TimeUnit.SECONDS);
                Set<Integer> bPids=new HashSet<>();h.ds.events.forEach(e->{if(e.event().equals("BORROW"))bPids.add(e.pid());});
                assertFalse(bPids.contains(pidA.get()));assertFalse(bPids.isEmpty());
                assertEquals(List.of(locked),h.jdbc.queryForList("select id from file_cleanup_task",String.class));
                release.countDown();a.get(5,TimeUnit.SECONDS);h.worker.recover();assertEquals(0,h.tasks());assertTrue(h.storage.objects.isEmpty());
                System.out.println("PG_SKIP_LOCKED A="+pidA.get()+" B="+bPids+" unlocked row processed before A release");
            } finally {release.countDown();executor.shutdownNow();}
        }
    }
    @ParameterizedTest @ValueSource(ints={2,5,10})
    void simultaneousUpdatesReadSameVersion(int requests) throws Exception {
        try(var h=harness(24)) {
            var seed=h.seed();var barrier=new CyclicBarrier(requests);Set<Long> versions=ConcurrentHashMap.newKeySet();
            h.storage.beforePut=()->{versions.add(h.em.find(Post.class,seed.postId()).getVersion());barrier(barrier);};
            var executor=Executors.newFixedThreadPool(requests);int ok=0,conflicts=0;
            try{
                List<Future<?>> futures=new ArrayList<>();for(int i=0;i<requests;i++)futures.add(executor.submit(()->h.update(seed,1)));
                for(var f:futures)try{f.get(25,TimeUnit.SECONDS);ok++;}catch(ExecutionException ex){
                    assertInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class,ex.getCause());conflicts++;
                }
                assertEquals(Set.of(0L),versions);assertEquals(1,ok);assertEquals(requests-1,conflicts);
                h.storage.beforePut=null;h.drain();assertEquals(h.refs(),h.storage.objects);assertEquals(1,h.refs().size());assertEquals(0,h.tasks());
                System.out.println("PG_CONCURRENT n="+requests+" same_version="+versions+" success="+ok+" conflict="+conflicts+" missing=0 orphan=0");
            }finally{executor.shutdownNow();}
        }
    }
    @Test void twoRealWorkersProcessSameQueueWithoutDoubleDelete() throws Exception {
        try(var h=harness(10)) {
            for(int i=0;i<6;i++)h.task("queued"+i); h.storage.deleteDelayMs=100;
            var executor=Executors.newFixedThreadPool(2);var start=new CyclicBarrier(2);
            try{
                var one=executor.submit(()->{barrier(start);h.worker.recover();});
                var two=executor.submit(()->{barrier(start);new FileCleanupWorker(h.cleanup).recover();});
                one.get(10,TimeUnit.SECONDS);two.get(10,TimeUnit.SECONDS);h.drain();
                assertEquals(0,h.tasks());assertTrue(h.storage.objects.isEmpty());assertEquals(6,h.storage.deleteCalls.get());
                System.out.println("PG_TWO_WORKERS deletes="+h.storage.deleteCalls+" max_parallel="+h.storage.maxDeleting+" pending=0");
            }finally{executor.shutdownNow();}
        }
    }
    @Test void activeUploadIsSkippedByRealWorker() throws Exception {
        try(var h=harness(10)) {
            var seed=h.seed();h.storage.putDelayMs=1000;var entered=new CountDownLatch(1);h.storage.beforePut=entered::countDown;
            var executor=Executors.newSingleThreadExecutor();
            try{
                var request=executor.submit(()->h.update(seed,1));assertTrue(entered.await(5,TimeUnit.SECONDS));
                h.worker.recover();assertEquals(1,h.tasks());assertEquals(0,h.storage.deleteCalls.get());
                request.get(10,TimeUnit.SECONDS);assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
            }finally{executor.shutdownNow();}
        }
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void realMigrationPreservesExistingDataAndPassesValidate(boolean nullableVersion) throws Exception {
        try(var h=harness(10)) {
            var seed=h.seed();h.jdbc.execute("drop table file_cleanup_task");
            if(nullableVersion){h.jdbc.execute("alter table post alter column version drop not null");h.jdbc.update("update post set version=null");}
            else h.jdbc.execute("alter table post drop column version");
            try(var connection=h.ds.getConnection()) {ScriptUtils.executeSqlScript(connection,new FileSystemResource("docs/file-consistency/sql/001-post-file-consistency.sql"));}
            assertEquals(0L,h.jdbc.queryForObject("select version from post where id=?",Long.class,seed.postId()));
            assertEquals("original",h.jdbc.queryForObject("select title from post where id=?",String.class,seed.postId()));
            assertEquals(Set.of(seed.url()),h.refs());assertEquals(0,h.tasks());
            assertTrue(h.jdbc.queryForObject("select column_default from information_schema.columns where table_schema=? and table_name='post' and column_name='version'",String.class,h.schema).contains("0"));
            assertEquals("NO",h.jdbc.queryForObject("select is_nullable from information_schema.columns where table_schema=? and table_name='post' and column_name='version'",String.class,h.schema));
            assertThrows(RuntimeException.class,()->h.jdbc.update("update post set version=null"));
            assertEquals(1,h.jdbc.queryForObject("select count(*) from pg_indexes where schemaname=? and indexname='idx_file_cleanup_due'",Integer.class,h.schema));
            List<String> columns=h.jdbc.queryForList("select column_name from information_schema.columns where table_schema=? and table_name='post' and column_name not in ('id','version') order by ordinal_position",String.class,h.schema);
            String columnList=columns.stream().map(name->"\""+name+"\"").collect(java.util.stream.Collectors.joining(","));
            assertEquals(0L,h.jdbc.queryForObject("insert into post("+columnList+") select "+columnList+" from post where id=? returning version",Long.class,seed.postId()));
            String task=h.task("schema-check");
            assertThrows(RuntimeException.class,()->h.jdbc.update("insert into file_cleanup_task select * from file_cleanup_task where id=?",task));
            assertThrows(RuntimeException.class,()->h.jdbc.update("insert into file_cleanup_task(id,url,attempts,state,next_attempt_at) values (?,'test',0,'READY',CURRENT_TIMESTAMP)",UUID.randomUUID().toString()));
            h.drain();h.validateSchema();
            System.out.println("PG_MIGRATION nullable_version="+nullableVersion+" original_data=preserved default=0 not_null=true index=true hibernate_validate=passed");
        }
    }
    @ParameterizedTest @ValueSource(strings={"upload","retire","delete"})
    void processCrashRecoveryAgainstIndependentPostgres(String stage,@org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        // 별도 JVM이 만든 스키마/테이블은 부모 컨테이너에 남는다. 자식은 운영 설정을 읽지 않는다.
        String schema="crash_"+UUID.randomUUID().toString().replace("-","");
        java.util.Properties settings=new java.util.Properties();settings.setProperty("url",PG.getJdbcUrl());settings.setProperty("username",PG.getUsername());settings.setProperty("password",PG.getPassword());settings.setProperty("schema",schema);
        Path config=root.resolve("local.properties");try(var out=Files.newOutputStream(config)){settings.store(out,"ephemeral container only");}
        runProbe(config,root.resolve("store"),stage, stage.equals("upload")?23:stage.equals("retire")?24:25);
        var admin=new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword()));
        assertEquals(1,admin.queryForObject("select count(*) from "+schema+".file_cleanup_task",Integer.class));
        assertEquals(0,admin.queryForObject("select count(*) from "+schema+".post",Integer.class));
        runProbe(config,root.resolve("store"),"recover",0);
        assertEquals(0,admin.queryForObject("select count(*) from "+schema+".file_cleanup_task",Integer.class));
        try(var files=Files.walk(root.resolve("store"))){assertEquals(0,files.filter(Files::isRegularFile).count());}
        admin.execute("drop schema "+schema+" cascade");
        System.out.println("PG_PROCESS_RECOVERY stage="+stage+" new_jvm=true refs=[] objects=[] pending=0");
    }
    private void runProbe(Path config,Path store,String stage,int exit) throws Exception {
        var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",System.getProperty("verification.classpath"),PgCrashProbe.class.getName(),config.toString(),store.toString(),stage)
                .redirectErrorStream(true).redirectOutput(config.resolveSibling(stage+".log").toFile()).start();
        try{
            assertTrue(process.waitFor(25,TimeUnit.SECONDS));
            String log=Files.readString(config.resolveSibling(stage+".log"));
            Path saved=Path.of(System.getProperty("verification.output"),"logs","pg-crash-"+stage+"-"+UUID.randomUUID()+".log");
            Files.writeString(saved,"observed_exit_code="+process.exitValue()+"\n"+log);
            assertEquals(exit,process.exitValue(),log);
        }
        finally{if(process.isAlive())process.destroyForcibly();}
    }
    static void await(CountDownLatch latch){try{if(!latch.await(15,TimeUnit.SECONDS))throw new IllegalStateException("SYNCHRONIZATION_TIMEOUT");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}}
    static void barrier(CyclicBarrier barrier){try{barrier.await(15,TimeUnit.SECONDS);}catch(Exception e){throw new IllegalStateException("BARRIER_TIMEOUT",e);}}
}
