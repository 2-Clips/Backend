package com.eclipse.consistency;
import com.eclipse.baseline.LockedPostServiceImpl;
import com.eclipse.baseline.LockedPostFileCleanup;

import com.eclipse.domain.post.service.*;
import com.eclipse.domain.post.dto.*;
import com.eclipse.domain.post.entity.*;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.post.repository.elasticsearch.*;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.s3.service.S3AsyncService;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.support.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/** 실제 JDBC 커밋/롤백 + 서비스 프록시. JPA 저장소와 파일 저장소는 장애 주입용 대역. */
class PostConsistencyTest {
    final boolean improved = Boolean.parseBoolean(System.getProperty("consistency.improved", "true"));
    S3AsyncService storage;
    PostRepository posts;
    MemberRepository members;
    PostElasticSearchRepository search;
    PostService service;
    JdbcTemplate jdbc;
    DataSourceTransactionManager manager;
    Set<String> objects;
    Post existing;
    boolean failSave, failCommit, failDelete, failConnectionCommit;
    java.util.concurrent.atomic.AtomicBoolean rejectCommit = new java.util.concurrent.atomic.AtomicBoolean();
    int uploadCount, failUploadAt;
    static final String OLD = "https://test.s3.amazonaws.com/post_images/owner/old";

    @BeforeEach void setup() throws Exception {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        var faultDs = new AbstractDataSource() {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                java.sql.Connection connection = ds.getConnection();
                return (java.sql.Connection) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{java.sql.Connection.class}, (proxy, method, arguments) -> {
                            if (method.getName().equals("commit") && rejectCommit.getAndSet(false))
                                throw new java.sql.SQLException("INJECTED_CONNECTION_COMMIT_FAILURE");
                            try { return method.invoke(connection, arguments); }
                            catch (java.lang.reflect.InvocationTargetException ex) { throw ex.getCause(); }
                        });
            }
            @Override public java.sql.Connection getConnection(String user, String password) throws java.sql.SQLException { return getConnection(); }
        };
        jdbc = new JdbcTemplate(faultDs);
        jdbc.execute("create table refs(url varchar(2000) primary key)");
        manager = new DataSourceTransactionManager(faultDs);
        manager.setRollbackOnCommitFailure(true);
        objects = java.util.concurrent.ConcurrentHashMap.newKeySet();
        storage = mock(S3AsyncService.class);
        posts = mock(PostRepository.class);
        members = mock(MemberRepository.class);
        search = mock(PostElasticSearchRepository.class);
        Member member = Member.builder().id(7L).nickName("tester").build();
        existing = Post.builder().id(10L).member(member).s3Id("owner").mediaItems(List.of(OLD)).build();
        when(members.findById(7L)).thenReturn(Optional.of(member));
        when(posts.findById(10L)).thenReturn(Optional.of(existing));
        when(posts.save(any())).thenAnswer(inv -> {
            if (failSave) throw new IllegalStateException("DB_SAVE");
            Post post = inv.getArgument(0);
            if (post.getId() == null) post.setId(10L);
            jdbc.update("delete from refs");
            for (String url : post.getMediaItems()) jdbc.update("insert into refs values (?)", url);
            if (failCommit) TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void beforeCommit(boolean readOnly) { throw new IllegalStateException("DB_COMMIT_PHASE"); }
            });
            if (failConnectionCommit) rejectCommit.set(true);
            return post;
        });
        doAnswer(inv -> { jdbc.update("delete from refs"); return null; }).when(posts).delete(any());
        doAnswer(inv -> {
            String url = "https://test.s3.amazonaws.com/" + inv.getArgument(0);
            if (++uploadCount == failUploadAt) return CompletableFuture.failedFuture(new IllegalStateException("UPLOAD"));
            objects.add(url);
            return CompletableFuture.completedFuture(url);
        }).when(storage).uploadFile(anyString(), any(), any());
        when(storage.listFilesInFolder(anyString())).thenAnswer(inv -> objects.stream()
                .map(url -> url.substring("https://test.s3.amazonaws.com/".length()))
                .filter(key -> key.startsWith(inv.getArgument(0))).toList());
        when(storage.deleteFiles(anyList())).thenAnswer(inv -> {
            if (failDelete) return CompletableFuture.failedFuture(new IllegalStateException("DELETE"));
            for (String key : (List<String>) inv.getArgument(0)) objects.remove("https://test.s3.amazonaws.com/" + key);
            return CompletableFuture.completedFuture(null);
        });
        // 개선 서비스의 추가 의존성은 별도 테스트 설정을 통해 공급한다.
        when(storage.publicUrlForKey(anyString())).thenAnswer(inv -> "https://test.s3.amazonaws.com/" + inv.getArgument(0));
        when(storage.ownedPostKey(anyString(), anyString())).thenAnswer(inv -> {
            String url = inv.getArgument(0);
            return url.startsWith("https://test.s3.amazonaws.com/post_images/" + inv.getArgument(1) + "/")
                    ? Optional.of(url.substring("https://test.s3.amazonaws.com/".length())) : Optional.empty();
        });
        Object target = createTarget();
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        service = (PostService) proxy.getProxy();
    }

    Object createTarget() throws Exception {
        var ctor = Arrays.stream((improved ? LockedPostServiceImpl.class : LegacyPostServiceImpl.class).getConstructors()).max(Comparator.comparingInt(java.lang.reflect.Constructor::getParameterCount)).orElseThrow();
        Map<Class<?>, Object> args = new HashMap<>();
        args.put(S3AsyncService.class, storage); args.put(PostRepository.class, posts);
        args.put(MemberRepository.class, members); args.put(CommentRepository.class, mock(CommentRepository.class));
        args.put(PostElasticSearchRepository.class, search); args.put(PostSearchRepositoryCustom.class, mock(PostSearchRepositoryCustom.class));
        configureImproved(args);
        return ctor.newInstance(Arrays.stream(ctor.getParameterTypes()).map(args::get).toArray());
    }
    com.eclipse.domain.post.file.PostFileCleanup cleanup;
    void configureImproved(Map<Class<?>, Object> args) throws Exception {
        if (!improved) return;
        jdbc.execute("create table file_cleanup_task(id varchar(36) primary key, object_key varchar(1024) not null, url varchar(2048) not null, post_id bigint, attempts int not null, state varchar(16) not null, next_attempt_at timestamp not null, last_error varchar(200))");
        cleanup = new LockedPostFileCleanup(jdbc, storage, posts, manager);
        args.put(com.eclipse.domain.post.file.PostFileCleanup.class, cleanup);
    }
    List<MultipartFile> files(int count) {
        List<MultipartFile> list = new ArrayList<>();
        for (int i = 0; i < count; i++) list.add(new MockMultipartFile("media", "same.png", "image/png", new byte[]{1}));
        return list;
    }
    void create(int count) {
        service.createPost(PostCreateDto.builder().title("제목").hashtags(Set.of()).mentions(Set.of())
                .visibility(VisibilityType.PUBLIC).commentsEnabled(true).build(), 7L, files(count));
    }
    void seed() { objects.add(OLD); jdbc.update("insert into refs values (?)", OLD); }
    @AfterEach void snapshot(TestInfo info) {
        Set<String> refs = new TreeSet<>(jdbc.queryForList("select url from refs", String.class));
        Set<String> orphan = new TreeSet<>(objects); orphan.removeAll(refs);
        Set<String> missing = new TreeSet<>(refs); missing.removeAll(objects);
        System.out.println("SNAPSHOT " + info.getDisplayName() + " refs=" + refs + " objects=" + objects + " orphan=" + orphan + " missing=" + missing);
    }
    @Test void normalCreate() { create(1); assertEquals(1, objects.size()); assertEquals(1, jdbc.queryForObject("select count(*) from refs", Integer.class)); }
    @Test void connectionCommitFailure() {
        failConnectionCommit = true;
        RuntimeException failure = assertThrows(RuntimeException.class, () -> create(1));
        System.out.println("EXCEPTION_POINT Connection.commit: " + failure.getClass().getSimpleName());
        assertEquals(0, jdbc.queryForObject("select count(*) from refs", Integer.class));
        assertEquals(improved ? 0 : 1, objects.size());
    }
    @Test void saveFailure() { failSave = true; assertThrows(RuntimeException.class, () -> create(1)); assertEquals(improved ? 0 : 1, objects.size()); }
    @Test void commitPhaseFailure() { failCommit = true; assertThrows(RuntimeException.class, () -> create(1)); assertEquals(0, jdbc.queryForObject("select count(*) from refs", Integer.class)); assertEquals(improved ? 0 : 1, objects.size()); }
    @Test void updateUploadFailure() { seed(); failUploadAt = 1; assertThrows(RuntimeException.class, () -> service.updatePost(10L, null, 7L, files(1))); assertTrue(objects.contains(OLD)); }
    @Test void partialUploadFailure() { failUploadAt = 2; assertThrows(RuntimeException.class, () -> create(2)); assertEquals(improved ? 0 : 1, objects.size()); }
    @Test void replacement() { seed(); service.updatePost(10L, null, 7L, files(1)); assertEquals(!improved, objects.contains(OLD)); }
    @Test void oldDeleteFailure() { seed(); failDelete = true; assertDoesNotThrow(() -> service.updatePost(10L, null, 7L, files(1))); assertTrue(objects.contains(OLD)); assertEquals(1, jdbc.queryForObject("select count(*) from refs", Integer.class)); }
    @Test void rollbackCleanupFailure() { failSave = true; failDelete = true; assertThrows(RuntimeException.class, () -> create(1)); assertEquals(1, objects.size()); }
    void improvedOnly() { Assumptions.assumeTrue(improved); }
    int tasks() { return jdbc.queryForObject("select count(*) from file_cleanup_task", Integer.class); }
    void retryAll() {
        jdbc.update("update file_cleanup_task set next_attempt_at = ?", java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)));
        cleanup.recoverDue();
    }
    @Test void cleanupFailureThenRetryAfterWorkerReconstruction() {
        improvedOnly(); failSave = true; failDelete = true;
        assertThrows(RuntimeException.class, () -> create(1));
        assertEquals(1, tasks());
        assertEquals(1, jdbc.queryForObject("select attempts from file_cleanup_task", Integer.class));
        failDelete = false;
        cleanup = new LockedPostFileCleanup(jdbc, storage, posts, manager);
        retryAll();
        assertTrue(objects.isEmpty()); assertEquals(0, tasks());
    }
    @Test void oldDeleteRetryAndDuplicateExecution() {
        improvedOnly(); seed(); failDelete = true;
        service.updatePost(10L, null, 7L, files(1));
        String id = jdbc.queryForObject("select id from file_cleanup_task", String.class);
        failDelete = false;
        cleanup.process(id); cleanup.process(id);
        assertFalse(objects.contains(OLD)); assertEquals(1, objects.size()); assertEquals(0, tasks());
    }
    @Test void textOnlyUpdateKeepsImages() {
        improvedOnly(); seed(); service.updatePost(10L, null, 7L, null);
        assertTrue(objects.contains(OLD)); assertEquals(List.of(OLD), existing.getMediaItems());
        verify(storage, never()).deleteFiles(anyList());
    }
    @Test void deletePostCommitAndRetry() {
        improvedOnly(); seed(); failDelete = true;
        assertDoesNotThrow(() -> service.deletePost(10L, 7L));
        assertEquals(0, jdbc.queryForObject("select count(*) from refs", Integer.class));
        assertEquals(1, tasks()); failDelete = false;
        when(posts.findById(10L)).thenReturn(Optional.empty());
        retryAll(); assertTrue(objects.isEmpty());
    }
    @Test void deletePostRollbackKeepsFiles() {
        improvedOnly(); seed();
        doAnswer(inv -> { jdbc.update("delete from refs"); throw new IllegalStateException("DELETE_DB"); }).when(posts).delete(any());
        assertThrows(RuntimeException.class, () -> service.deletePost(10L, 7L));
        assertEquals(List.of(OLD), jdbc.queryForList("select url from refs", String.class));
        assertTrue(objects.contains(OLD)); assertEquals(0, tasks());
    }
    @Test void forbiddenUpdateDoesNotUpload() {
        improvedOnly(); seed();
        assertThrows(RuntimeException.class, () -> service.updatePost(10L, null, 99L, files(1)));
        verify(storage, never()).uploadFile(anyString(), any(), any());
        assertEquals(0, tasks());
    }
    @Test void referencedFileIsNotDeleted() {
        improvedOnly(); seed();
        new TransactionTemplate(manager).executeWithoutResult(status -> cleanup.retire(existing, List.of(OLD)));
        assertTrue(objects.contains(OLD)); assertEquals(1, tasks());
        verify(storage, never()).deleteFiles(anyList());
    }
    @Test void differentOwnerUrlIsNotDeleted() {
        improvedOnly(); seed();
        String foreign = "https://test.s3.amazonaws.com/post_images/another/secret";
        objects.add(foreign);
        new TransactionTemplate(manager).executeWithoutResult(status -> cleanup.retire(existing, List.of(foreign)));
        assertTrue(objects.contains(foreign)); assertEquals(0, tasks());
        verify(storage, never()).deleteFiles(anyList());
    }
    @Test void sameFilenameGetsDistinctObjectKeys() {
        improvedOnly(); create(2); assertEquals(2, objects.size()); assertEquals(0, tasks());
    }
    @Test void synchronousUploadFailureIsCompensated() {
        improvedOnly();
        doThrow(new IllegalStateException("SYNC_UPLOAD")).when(storage).uploadFile(anyString(), any(), any());
        assertThrows(RuntimeException.class, () -> create(1));
        assertEquals(0, tasks()); assertTrue(objects.isEmpty());
    }
    @Test void workerCannotDeleteActiveUpload() throws Exception {
        improvedOnly();
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(inv -> {
            String url = "https://test.s3.amazonaws.com/" + inv.getArgument(0);
            entered.countDown();
            if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("TEST_TIMEOUT");
            objects.add(url); return CompletableFuture.completedFuture(url);
        }).when(storage).uploadFile(anyString(), any(), any());
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var request = executor.submit(() -> create(1));
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            String id = jdbc.queryForObject("select id from file_cleanup_task", String.class);
            var worker = executor.submit(() -> cleanup.process(id));
            // 업로드를 멈춘 채 워커의 SKIP LOCKED 완료를 확인한다.
            worker.get(5, java.util.concurrent.TimeUnit.SECONDS);
            verify(storage, never()).deleteFiles(anyList());
            release.countDown();
            request.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, objects.size()); assertEquals(0, tasks());
            verify(storage, never()).deleteFiles(anyList());
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test void permanentPermissionFailureIsBlocked() {
        improvedOnly(); seed();
        doReturn(CompletableFuture.failedFuture(software.amazon.awssdk.services.s3.model.S3Exception.builder()
                .statusCode(403).message("denied").build())).when(storage).deleteFiles(anyList());
        assertDoesNotThrow(() -> service.updatePost(10L, null, 7L, files(1)));
        assertEquals("BLOCKED", jdbc.queryForObject("select state from file_cleanup_task", String.class));
        clearInvocations(storage);
        retryAll(); verify(storage, never()).deleteFiles(anyList());
        assertEquals(1, tasks());
    }

}
