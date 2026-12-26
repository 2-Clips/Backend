package com.eclipse.verification;

import com.eclipse.domain.post.dto.*;
import com.eclipse.domain.post.entity.*;
import com.eclipse.domain.post.service.PostWriteTransactions;
import com.eclipse.domain.post.file.PostFileCleanup;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(90)
class PostFileConsistencyIntegrationTest extends PostgresVerificationBase {
    PgHarness harness(int pool){return new PgHarness(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword(),pool,"files_"+UUID.randomUUID().toString().replace("-",""),true,true);}
    static PostWriteTransactions writes(PgHarness h){return new PostWriteTransactions(h.posts,h.members,h.cleanup,h.manager,h.em);}
    static void finishRecovery(PgHarness h){
        // 긴 lease·재확인 대기 없이 복구 상태 전이를 검증한다.
        h.jdbc.update("update file_cleanup_task set next_attempt_at=clock_timestamp()-interval '1 second',verify_until=clock_timestamp()-interval '1 second',"+
                "lease_until=case when state in ('UPLOADING','PROCESSING') then clock_timestamp()-interval '1 second' else lease_until end");
        h.cleanup.recoverDue();
        assertEquals(0,h.tasks());assertEquals(h.refs(),h.storage.objects);
    }
    static void noMissing(PgHarness h){assertTrue(h.storage.objects.containsAll(h.refs()));}

    @Test void createAndReplaceKeepApiPayloadAndReferences(){
        try(var h=harness(5)){
            var seed=h.seed();
            var dto=PostCreateDto.builder().title("new").build();
            var created=h.service.createPost(dto,seed.memberId(),List.of(new org.springframework.mock.web.MockMultipartFile("media","a.png","image/png",new byte[]{1})));
            assertNotNull(created.getPostId());assertEquals("new",created.getTitle());assertEquals(1,created.getMediaItems().size());
            var replaced=h.update(seed,2);assertEquals(2,new HashSet<>(replaced.getMediaItems()).size());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
        }
    }
    @Test void createDatabaseFailureTracksOnlyNewObjects(){try(var h=harness(5)){
        var seed=h.seed();var dto=PostCreateDto.builder().title("x".repeat(101)).build();
        assertThrows(RuntimeException.class,()->h.service.createPost(dto,seed.memberId(),List.of(new org.springframework.mock.web.MockMultipartFile("media","a.png","image/png",new byte[]{1}))));
        assertEquals(Set.of(seed.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(1,h.tasks());finishRecovery(h);
    }}
    @Test void repeatedUpdateRequestKeepsOnlyLatestGeneration(){try(var h=harness(5)){
        var seed=h.seed();var first=h.update(seed,1).getMediaItems();var second=h.update(seed,1).getMediaItems();
        assertNotEquals(first,second);assertEquals(new HashSet<>(second),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
    }}
    @Test void textOnlyUpdateKeepsExistingImage(){try(var h=harness(5)){var s=h.seed();h.update(s,0,PostUpdateDto.builder().title("text").build());assertEquals(Set.of(s.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());}}
    @Test void externalPutAndDeleteHaveNoBoundConnection() throws Exception {
        try(var h=harness(5)){
            var s=h.seed();h.ds.events.clear();h.storage.putDelayMs=300;h.storage.deleteDelayMs=300;
            h.storage.beforePut=()->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertEquals(-1,h.ds.boundPid());assertEquals(0,h.pool.getHikariPoolMXBean().getActiveConnections());};
            h.update(s,1);
            var events=List.copyOf(h.ds.events);
            assertTrue(events.stream().anyMatch(e->e.event().equals("PUT_START")));
            for(var e:events)if(e.event().equals("PUT_START")||e.event().equals("DELETE_START"))assertEquals(-1,e.pid());
            assertEquals(h.refs(),h.storage.objects);
        }
    }
    @Test void ambientTransactionIsRejectedBeforeAnyPut(){try(var h=harness(5)){var s=h.seed();assertThrows(RuntimeException.class,()->h.tx().executeWithoutResult(status->h.update(s,1)));assertEquals(0,h.tasks());assertEquals(Set.of(s.url()),h.storage.objects);}}
    @Test void ambientEmptySynchronizationIsRejectedBeforeJdbcOrPut(){try(var h=harness(5)){
        var seed=h.seed();TransactionSynchronizationManager.initSynchronization();
        try{assertThrows(IllegalStateException.class,()->h.update(seed,1));}
        finally{TransactionSynchronizationManager.clearSynchronization();}
        assertEquals(0,h.tasks());assertEquals(Set.of(seed.url()),h.storage.objects);
    }}
    @Test void forbiddenInitialOwnerDoesNotUpload(){try(var h=harness(5)){var s=h.seed();assertThrows(IllegalArgumentException.class,()->h.service.updatePost(s.postId(),null,-1L,List.of(new org.springframework.mock.web.MockMultipartFile("media",new byte[]{1}))));assertEquals(0,h.tasks());assertEquals(Set.of(s.url()),h.storage.objects);}}
    @Test void partialUploadFailureKeepsOldFileAndRecoveryTickets(){try(var h=harness(5)){var s=h.seed();var count=new AtomicInteger();h.storage.beforePut=()->h.storage.failPut=count.incrementAndGet()==2;assertThrows(RuntimeException.class,()->h.update(s,3));assertEquals(Set.of(s.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(3,h.tasks());finishRecovery(h);}}
    @Test void uploadResponseLostAfterActualPutIsCompensated(){try(var h=harness(5)){var s=h.seed();h.storage.afterPut=()->{throw new IllegalStateException("PUT_RESPONSE_LOST");};assertThrows(RuntimeException.class,()->h.update(s,1));assertEquals(Set.of(s.url()),h.storage.objects);assertEquals(1,h.tasks());finishRecovery(h);}}
    @Test void commitAcknowledgementLostDoesNotDeleteAdoptedObject(){try(var h=harness(5)){
        var seed=h.seed();h.storage.afterPut=()->h.ds.afterCommit=()->{throw new IllegalStateException("COMMIT_ACK_LOST_AFTER_PHYSICAL_SUCCESS");};
        assertThrows(RuntimeException.class,()->h.update(seed,1));assertFalse(h.refs().contains(seed.url()));noMissing(h);
        h.storage.afterPut=null;h.drain();assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());

    }}
    @Test void deleteResponseLostRetriesMissingKeySafely(){try(var h=harness(5)){
        var seed=h.seed();h.storage.afterDelete=()->{throw new IllegalStateException("DELETE_RESPONSE_LOST");};
        assertDoesNotThrow(()->h.update(seed,1));assertEquals(1,h.tasks());assertEquals(h.refs(),h.storage.objects);
        h.storage.afterDelete=null;finishRecovery(h);
    }}
    @Test void cleanupResultCommitFailureRetainsRecoverableJob(){try(var h=harness(5)){
        String id=h.task("result-commit-failure");h.jdbc.execute("create table task_guard(id varchar(36) references file_cleanup_task(id) deferrable initially deferred)");h.jdbc.update("insert into task_guard values(?)",id);h.ds.events.clear();
        h.cleanup.process(id);assertEquals(1,h.ds.count("COMMIT_FAIL"));assertEquals(1,h.tasks());assertTrue(h.storage.objects.isEmpty());
        assertEquals("READY",h.jdbc.queryForObject("select state from file_cleanup_task",String.class));h.jdbc.execute("drop table task_guard");finishRecovery(h);
    }}
    @org.springframework.context.annotation.Configuration
    @org.springframework.transaction.annotation.EnableTransactionManagement
    static class TxWiring { }
    @Test void realSpringBeanWiringKeepsFacadeOutsideTransaction(){try(var h=harness(5)){
        var seed=h.seed();try(var context=new org.springframework.context.annotation.AnnotationConfigApplicationContext()){
            var factory=context.getBeanFactory();factory.registerSingleton("entityManagerFactory",h.emf);factory.registerSingleton("transactionManager",h.manager);factory.registerSingleton("jdbcTemplate",h.jdbc);
            factory.registerSingleton("storage",h.storage);factory.registerSingleton("posts",h.posts);factory.registerSingleton("members",h.members);
            var repositoryFactory=new org.springframework.data.jpa.repository.support.JpaRepositoryFactory(h.em);
            factory.registerSingleton("comments",repositoryFactory.getRepository(com.eclipse.domain.comment.repository.CommentRepository.class));
            factory.registerSingleton("search",java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{com.eclipse.domain.post.repository.elasticsearch.PostElasticSearchRepository.class},(proxy,method,args)->method.getName().equals("save")?args[0]:null));
            factory.registerSingleton("searchCustom",java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{com.eclipse.domain.post.repository.elasticsearch.PostSearchRepositoryCustom.class},(proxy,method,args)->null));
            context.register(TxWiring.class,com.eclipse.domain.post.file.FileOperationPolicy.class,PostFileCleanup.class,PostWriteTransactions.class,com.eclipse.domain.post.service.PostServiceImpl.class);context.refresh();
            var service=context.getBean(com.eclipse.domain.post.service.PostService.class);assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(service));
            h.storage.beforePut=()->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertFalse(TransactionSynchronizationManager.isSynchronizationActive());assertEquals(-1,h.ds.boundPid());};
            service.updatePost(seed.postId(),null,seed.memberId(),List.of(new org.springframework.mock.web.MockMultipartFile("media","a.png","image/png",new byte[]{1})));
            assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());
        }
    }}
    @Test void actualFlushFailureKeepsReferencesAndRecoverableJournal(){try(var h=harness(5)){var s=h.seed();h.ds.events.clear();assertThrows(RuntimeException.class,()->h.update(s,1,PostUpdateDto.builder().title("x".repeat(101)).build()));assertEquals(0,h.ds.count("COMMIT_FAIL"));assertEquals(Set.of(s.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(1,h.tasks());finishRecovery(h);}}
    @Test void actualDeferredCommitFailureAfterUploadKeepsOldReference(){try(var h=harness(5)){
        var s=h.seed();h.jdbc.execute("create table guard_values(id bigint primary key)");h.jdbc.update("insert into guard_values values(1)");
        h.jdbc.execute("alter table post add column guard_id bigint default 1");h.jdbc.execute("alter table post add constraint deferred_guard foreign key(guard_id) references guard_values(id) deferrable initially deferred");
        h.jdbc.execute("create function reject_post_commit() returns trigger language plpgsql as $$ begin NEW.guard_id := 2; return NEW; end $$");
        h.jdbc.execute("create trigger commit_failure before update on post for each row execute function reject_post_commit()");
        h.ds.events.clear();assertThrows(RuntimeException.class,()->h.update(s,1));assertEquals(1,h.ds.count("COMMIT_FAIL"));
        assertEquals(Set.of(s.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(1,h.tasks());finishRecovery(h);

    }}
    @Test void workerDoesNotClaimLiveUploadingState(){try(var h=harness(5)){var s=h.seed();h.storage.beforePut=()->{h.worker.recover();assertEquals("UPLOADING",h.jdbc.queryForObject("select state from file_cleanup_task",String.class));assertEquals(0,h.storage.deleteCalls.get());};h.update(s,1);assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());}}
    @Test void deletionDuringPutPreventsFinalAdoption(){try(var h=harness(5)){var s=h.seed();h.storage.beforePut=()->h.service.deletePost(s.postId(),s.memberId());assertThrows(IllegalArgumentException.class,()->h.update(s,1));assertTrue(h.refs().isEmpty());finishRecovery(h);}}
    @Test void ownerChangeDuringPutIsRevalidated(){try(var h=harness(5)){var s=h.seed();var other=h.seed();h.storage.beforePut=()->h.jdbc.update("update post set author_id=? where id=?",other.memberId(),s.postId());assertThrows(IllegalArgumentException.class,()->h.update(s,1));assertTrue(h.refs().contains(s.url()));noMissing(h);finishRecovery(h);}}
    @Test void expiredUploadCannotBeAdoptedAfterWorkerClaim(){try(var h=harness(5)){var s=h.seed();var db=writes(h);var plan=db.prepare(s.postId(),s.memberId(),1);var ticket=plan.tickets().getFirst();h.storage.uploadFile(ticket.key(),new byte[]{1},"image/png").join();h.jdbc.update("update file_cleanup_task set lease_until=clock_timestamp()-interval '1 second' where id=?",ticket.id());var claim=h.cleanup.claim(ticket.id());assertNotNull(claim);assertThrows(org.springframework.dao.OptimisticLockingFailureException.class,()->db.update(plan,null));h.storage.deleteFiles(List.of(claim.key())).join();h.cleanup.complete(claim);assertEquals(Set.of(s.url()),h.refs());finishRecovery(h);}}
    @Test void expiredUploadFailsAdoptionEvenBeforeWorkerRuns(){try(var h=harness(5)){var s=h.seed();var db=writes(h);var plan=db.prepare(s.postId(),s.memberId(),1);h.jdbc.update("update file_cleanup_task set lease_until=clock_timestamp()-interval '1 second'");assertThrows(org.springframework.dao.OptimisticLockingFailureException.class,()->db.update(plan,null));assertEquals(Set.of(s.url()),h.refs());finishRecovery(h);}}
    @Test void liveCompletionRacingWorkerOnlyAdoptsOrPreservesFile() throws Exception {try(var h=harness(5)){var s=h.seed();var db=writes(h);var plan=db.prepare(s.postId(),s.memberId(),1);var ticket=plan.tickets().getFirst();h.storage.uploadFile(ticket.key(),new byte[]{1},"image/png").join();var executor=Executors.newFixedThreadPool(2);try{var a=executor.submit(()->db.update(plan,null));var b=executor.submit(h.worker::recover);var saved=a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);saved.cleanupIds().forEach(h.cleanup::process);assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());}finally{executor.shutdownNow();}}}
    @ParameterizedTest @ValueSource(ints={2,5,10}) void simultaneousUpdatesUseOriginalVersionAndPreserveWinner(int n) throws Exception {try(var h=harness(24)){
        var s=h.seed();var barrier=new CyclicBarrier(n);var counter=new AtomicInteger();Set<Long> versions=ConcurrentHashMap.newKeySet();
        h.afterFind=post->{if(post.getId().equals(s.postId())&&counter.incrementAndGet()<=n){versions.add(post.getVersion());barrier(barrier);}};
        var executor=Executors.newFixedThreadPool(n);int ok=0,conflicts=0;try{List<Future<?>> fs=new ArrayList<>();for(int i=0;i<n;i++)fs.add(executor.submit(()->h.update(s,1)));
            for(var f:fs)try{f.get(20,TimeUnit.SECONDS);ok++;}catch(ExecutionException e){assertInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class,e.getCause());conflicts++;}
            h.afterFind=null;assertEquals(Set.of(0L),versions);assertEquals(1,ok);assertEquals(n-1,conflicts);assertEquals(h.refs(),h.storage.objects);finishRecovery(h);

        }finally{executor.shutdownNow();}
    }}
    @Test void staleProcessingResultsCannotOverwriteNewClaim(){try(var h=harness(5)){String id=h.task("reclaim");var one=h.cleanup.claim(id);assertNotNull(one);assertNull(h.cleanup.claim(id));h.jdbc.update("update file_cleanup_task set lease_until=clock_timestamp()-interval '1 second' where id=?",id);var two=h.cleanup.claim(id);assertNotEquals(one.token(),two.token());h.cleanup.complete(one);h.cleanup.fail(one,new RuntimeException("LATE_FAILURE"));assertEquals(two.token(),h.jdbc.queryForObject("select owner_token from file_cleanup_task where id=?",String.class,id));h.storage.deleteFiles(List.of(two.key())).join();h.cleanup.complete(two);assertEquals(0,h.tasks());assertTrue(h.storage.objects.isEmpty());}}
    @Test void duplicateWorkersDoNotDeleteSameLiveClaimTwice() throws Exception {try(var h=harness(5)){String id=h.task("duplicate");h.storage.deleteDelayMs=200;var executor=Executors.newFixedThreadPool(2);try{var start=new CyclicBarrier(2);var a=executor.submit(()->{barrier(start);h.cleanup.process(id);});var b=executor.submit(()->{barrier(start);h.cleanup.process(id);});a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);assertEquals(1,h.storage.deleteCalls.get());assertEquals(0,h.tasks());assertTrue(h.storage.objects.isEmpty());}finally{executor.shutdownNow();}}}
    @Test void currentReferenceIsBlockedRatherThanDeleted(){try(var h=harness(5)){var s=h.seed();String id=UUID.randomUUID().toString();h.jdbc.update("insert into file_cleanup_task(id,object_key,url,post_id,attempts,state,next_attempt_at) values (?,?,?,?,0,'READY',clock_timestamp())",id,s.url().substring(h.storage.publicUrlForKey("").length()),s.url(),s.postId());h.cleanup.process(id);assertEquals("BLOCKED",h.jdbc.queryForObject("select state from file_cleanup_task",String.class));assertEquals(0,h.storage.deleteCalls.get());assertEquals(h.refs(),h.storage.objects);}}
    @Test void deleteFailureIsRetriedWithoutReversingCommit(){try(var h=harness(5)){var s=h.seed();h.storage.failDelete=true;assertDoesNotThrow(()->h.update(s,1));assertEquals(1,h.tasks());assertEquals(1,h.jdbc.queryForObject("select attempts from file_cleanup_task",Integer.class));noMissing(h);h.storage.failDelete=false;finishRecovery(h);}}
    @Test void permissionDeleteFailureRemainsBlocked(){try(var h=harness(5)){var s=h.seed();h.storage.deleteException=software.amazon.awssdk.services.s3.model.S3Exception.builder().statusCode(403).message("synthetic").build();h.update(s,1);assertEquals("BLOCKED",h.jdbc.queryForObject("select state from file_cleanup_task",String.class));noMissing(h);}}
    @Test void deletingPostCommitsBeforeOutsideDelete(){try(var h=harness(5)){var s=h.seed();h.storage.deleteDelayMs=100;h.service.deletePost(s.postId(),s.memberId());assertTrue(h.refs().isEmpty());assertTrue(h.storage.objects.isEmpty());assertEquals(0,h.tasks());}}
    @Test void postDeleteRollbackDoesNotEnqueueExternalDeletion(){try(var h=harness(5)){var s=h.seed();h.jdbc.execute("create table deletion_guard(post_id bigint references post(id))");h.jdbc.update("insert into deletion_guard values(?)",s.postId());assertThrows(RuntimeException.class,()->h.service.deletePost(s.postId(),s.memberId()));assertEquals(Set.of(s.url()),h.refs());assertEquals(h.refs(),h.storage.objects);assertEquals(0,h.tasks());assertEquals(0,h.storage.deleteCalls.get());}}
    @Test void osivCacheCannotHideConcurrentVersionChange(){try(var h=harness(5)){var s=h.seed();var request=h.emf.createEntityManager();TransactionSynchronizationManager.bindResource(h.emf,new org.springframework.orm.jpa.EntityManagerHolder(request));try{h.storage.beforePut=()->h.jdbc.update("update post set version=version+1,title='other' where id=?",s.postId());assertThrows(org.springframework.dao.OptimisticLockingFailureException.class,()->h.update(s,1));assertEquals("other",h.jdbc.queryForObject("select title from post where id=?",String.class,s.postId()));noMissing(h);finishRecovery(h);}finally{TransactionSynchronizationManager.unbindResource(h.emf);request.close();}}}
    @Test void boundedTimeoutAndLatePutAreRechecked() throws Exception {try(var h=harness(5)){var s=h.seed();h.update(s,0);var policy=h.cleanup.policy();policy.setUploadTimeoutMs(200);policy.setUploadGraceMs(100);policy.setRecheckDelayMs(20);policy.setTombstoneRetentionMs(2000);var completed=new CountDownLatch(1);h.storage.putDelayMs=600;h.storage.afterPut=completed::countDown;assertThrows(RuntimeException.class,()->h.update(s,1));assertEquals(1,h.tasks());assertTrue(completed.await(5,TimeUnit.SECONDS));assertEquals(2,h.storage.objects.size());h.drain();assertEquals(Set.of(s.url()),h.storage.objects);assertEquals(1,h.tasks());finishRecovery(h);}}
    @Test void putAfterRetentionShowsDocumentedFiniteWindowGap() throws Exception {try(var h=harness(5)){var s=h.seed();h.update(s,0);h.cleanup.policy().setUploadTimeoutMs(200);h.storage.putDelayMs=800;var done=new CountDownLatch(1);h.storage.afterPut=done::countDown;assertThrows(RuntimeException.class,()->h.update(s,1));finishRecovery(h);assertTrue(done.await(5,TimeUnit.SECONDS));Set<String> orphan=new HashSet<>(h.storage.objects);orphan.removeAll(h.refs());assertEquals(1,orphan.size());for(String url:orphan)h.storage.deleteFiles(List.of(url.substring(h.storage.publicUrlForKey("").length()))).join();assertEquals(h.refs(),h.storage.objects);}}
    @Test void migrationPreservesOldReadyBlockedRowsAndValidates() throws Exception {
        String schema="migration_"+UUID.randomUUID().toString().replace("-","");PgHarness.Seed seed;Set<String> objects;
        try(var old=new PgHarness(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword(),5,schema,true,false)){
            seed=old.seed();old.task("ready");String blocked=old.task("blocked");old.jdbc.update("update file_cleanup_task set state='BLOCKED',attempts=3,last_error='SYNTHETIC' where id=?",blocked);objects=Set.copyOf(old.storage.objects);
            old.jdbc.execute("alter table file_cleanup_task drop constraint if exists ck_file_operation_state");
            old.jdbc.execute("alter table file_cleanup_task drop column owner_token, drop column lease_until cascade, drop column verify_until");
            try(var connection=old.ds.getConnection()){ScriptUtils.executeSqlScript(connection,new FileSystemResource("docs/file-consistency/sql/002-file-operation-leases.sql"));}
        }
        try(var next=new PgHarness(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword(),5,schema,false,true)){
            next.storage.objects.addAll(objects);assertEquals(1,next.jdbc.queryForObject("select count(*) from file_cleanup_task where state='READY'",Integer.class));assertEquals(1,next.jdbc.queryForObject("select count(*) from file_cleanup_task where state='BLOCKED' and attempts=3 and last_error='SYNTHETIC'",Integer.class));assertEquals("original",next.posts.findById(seed.postId()).orElseThrow().getTitle());next.validateSchema();
            assertEquals(1,next.jdbc.queryForObject("select count(*) from pg_indexes where schemaname=? and indexname='idx_file_cleanup_lease'",Integer.class,schema));noMissing(next);
        }
    }
    @ParameterizedTest @ValueSource(strings={"before-put","after-put","after-commit","after-claim","after-delete","before-job-commit"})
    void realJvmCrashRecovery(String stage,@TempDir Path root) throws Exception {
        String schema="crash_files_"+UUID.randomUUID().toString().replace("-","");Properties config=new Properties();config.setProperty("url",PG.getJdbcUrl());config.setProperty("username",PG.getUsername());config.setProperty("password",PG.getPassword());config.setProperty("schema",schema);Path settings=root.resolve("local.properties");try(var out=Files.newOutputStream(settings)){config.store(out,"ephemeral test container only");}
        int exit=switch(stage){case "before-put"->22;case "after-put"->23;case "after-commit"->24;case "after-claim"->26;case "after-delete"->25;default->27;};
        probe(settings,root.resolve("objects"),stage,exit);
        var jdbc=new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword()));assertEquals(1,jdbc.queryForObject("select count(*) from "+schema+".file_cleanup_task",Integer.class));
        jdbc.update("update "+schema+".file_cleanup_task set lease_until=clock_timestamp()-interval '1 second',verify_until=clock_timestamp()-interval '1 second',next_attempt_at=clock_timestamp()-interval '1 second'");
        probe(settings,root.resolve("objects"),"recover",0);assertEquals(0,jdbc.queryForObject("select count(*) from "+schema+".file_cleanup_task",Integer.class));
        Set<String> refs=new HashSet<>(jdbc.queryForList("select jsonb_array_elements_text(media_items) from "+schema+".post",String.class));Set<String> files=new HashSet<>();try(var paths=Files.walk(root.resolve("objects"))){paths.filter(Files::isRegularFile).forEach(p->files.add("https://verification.invalid/"+root.resolve("objects").relativize(p).toString()));}
        assertEquals(refs,files);jdbc.execute("drop schema "+schema+" cascade");
    }
    private void probe(Path settings,Path objects,String stage,int exit) throws Exception {var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",System.getProperty("file.test.classpath"),FileRecoveryCrashProbe.class.getName(),settings.toString(),objects.toString(),stage).redirectErrorStream(true).redirectOutput(settings.resolveSibling(stage+".log").toFile()).start();try{assertTrue(process.waitFor(25,TimeUnit.SECONDS));String log=Files.readString(settings.resolveSibling(stage+".log"));assertEquals(exit,process.exitValue(),log);}finally{if(process.isAlive())process.destroyForcibly();}}
    @ParameterizedTest @ValueSource(booleans={false,true})
    void realMigrationPreservesExistingDataAndPassesValidate(boolean nullableVersion) throws Exception {
        try(var h=harness(5)) {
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
            try(var connection=h.ds.getConnection()) {ScriptUtils.executeSqlScript(connection,new FileSystemResource("docs/file-consistency/sql/002-file-operation-leases.sql"));}
            h.drain();h.validateSchema();
        }
    }

    @Test void synchronousUploadFailureKeepsOldFileAndRecoversAllTickets() {
        try (var h = harness(5)) {
            var seed = h.seed();
            h.storage.beforePut = () -> { throw new IllegalStateException("SYNCHRONOUS_PUT_FAILURE"); };
            assertThrows(RuntimeException.class, () -> h.update(seed, 2));
            assertEquals(Set.of(seed.url()), h.refs());
            assertEquals(h.refs(), h.storage.objects);
            assertEquals(2, h.tasks());
            finishRecovery(h);
        }
    }

    @Test void rollbackCleanupFailureIsRetriedAfterWorkerReconstruction() {
        try (var h = harness(5)) {
            var seed = h.seed();
            h.storage.failDelete = true;
            var dto = PostCreateDto.builder().title("x".repeat(101)).build();
            assertThrows(RuntimeException.class, () -> h.service.createPost(dto, seed.memberId(),
                    List.of(new org.springframework.mock.web.MockMultipartFile("media", "a.png", "image/png", new byte[]{1}))));
            assertEquals(Set.of(seed.url()), h.refs());
            assertEquals(1, h.tasks());
            assertEquals(2, h.storage.objects.size());
            h.storage.failDelete = false;
            h.jdbc.update("update file_cleanup_task set next_attempt_at=clock_timestamp()-interval '1 second',verify_until=clock_timestamp()-interval '1 second'");
            new com.eclipse.domain.post.file.FileCleanupWorker(h.cleanup).recover();
            assertEquals(0, h.tasks());
            assertEquals(h.refs(), h.storage.objects);
        }
    }

    @Test void postDeletionFailureIsRetriedIdempotently() {
        try (var h = harness(5)) {
            var seed = h.seed();
            h.storage.failDelete = true;
            h.service.deletePost(seed.postId(), seed.memberId());
            assertTrue(h.refs().isEmpty());
            assertEquals(Set.of(seed.url()), h.storage.objects);
            assertEquals(1, h.tasks());
            h.storage.failDelete = false;
            finishRecovery(h);
            h.worker.recover();
            assertEquals(0, h.tasks());
            assertTrue(h.storage.objects.isEmpty());
        }
    }

    static void barrier(CyclicBarrier barrier) {
        try { barrier.await(15, TimeUnit.SECONDS); }
        catch (Exception failure) { throw new IllegalStateException("BARRIER_TIMEOUT", failure); }
    }
}
