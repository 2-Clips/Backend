package com.eclipse.consistency;
import com.eclipse.baseline.LockedPostServiceImpl;
import com.eclipse.baseline.LockedPostFileCleanup;

import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.post.dto.PostUpdateDto;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.post.repository.elasticsearch.*;
import com.eclipse.domain.post.service.*;
import com.eclipse.domain.post.file.PostFileCleanup;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.s3.service.S3AsyncService;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.mock.web.MockMultipartFile;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

/** 애플리케이션 자동 구성 없이 실제 엔티티/JPA 저장소/DB 커밋을 사용하는 통합 테스트. */
class PostJpaConsistencyTest {
    static LocalContainerEntityManagerFactoryBean factory;
    static EntityManagerFactory emf;
    static DriverManagerDataSource ds;
    JpaTransactionManager manager;
    PostRepository posts;
    PostService service;
    S3AsyncService storage;
    PostFileCleanup cleanup;
    Set<String> objects;
    Long postId, memberId;
    String old;

    @BeforeAll static void start() {
        ds = new DriverManagerDataSource("jdbc:h2:mem:jpa_files;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds);
        factory.setPackagesToScan("com.eclipse.domain", "com.eclipse.global.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet(); emf = factory.getObject();
    }
    @AfterAll static void stop() { if (factory != null) factory.destroy(); }
    @BeforeEach void setup() {
        manager = new JpaTransactionManager(emf);
        manager.setDataSource(ds);
        EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        var repos = new JpaRepositoryFactory(em);
        posts = repos.getRepository(PostRepository.class);
        MemberRepository members = repos.getRepository(MemberRepository.class);
        objects = ConcurrentHashMap.newKeySet();
        storage = mock(S3AsyncService.class);
        when(storage.publicUrlForKey(anyString())).thenAnswer(inv -> "https://test.s3.amazonaws.com/" + inv.getArgument(0));
        when(storage.ownedPostKey(anyString(), anyString())).thenAnswer(inv -> Optional.of(((String) inv.getArgument(0)).substring("https://test.s3.amazonaws.com/".length())));
        doAnswer(inv -> {
            String url = "https://test.s3.amazonaws.com/" + inv.getArgument(0);
            objects.add(url); return CompletableFuture.completedFuture(url);
        }).when(storage).uploadFile(anyString(), any(), any());
        when(storage.deleteFiles(anyList())).thenAnswer(inv -> {
            for (String key : (List<String>) inv.getArgument(0)) objects.remove("https://test.s3.amazonaws.com/" + key);
            return CompletableFuture.completedFuture(null);
        });
        cleanup = new LockedPostFileCleanup(new JdbcTemplate(ds), storage, posts, manager);
        var target = new LockedPostServiceImpl(cleanup, storage, posts, members, mock(CommentRepository.class),
                mock(PostElasticSearchRepository.class), mock(PostSearchRepositoryCustom.class));
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        service = (PostService) proxy.getProxy();
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            var now = LocalDateTime.now();
            Member member = Member.builder().name("테스트").email(UUID.randomUUID() + "@test.invalid")
                    .password("test").nickName(UUID.randomUUID().toString()).school("학교").department("학부").studentId("1")
                    .createdAt(now).updatedAt(now).build();
            em.persist(member); memberId = member.getId();
            old = "https://test.s3.amazonaws.com/post_images/" + UUID.randomUUID() + "/old";
            String folder = old.split("/")[4];
            Post post = Post.builder().member(member).title("기존").s3Id(folder).mediaItems(List.of(old))
                    .commentsEnabled(true).createdAt(now).updatedAt(now).build();
            em.persist(post); postId = post.getId(); objects.add(old);
        });
    }
    @Test void actualJpaCommitReplacesAndDeletesOldObject() {
        service.updatePost(postId, null, memberId, List.of(new MockMultipartFile("media", "a.png", "image/png", new byte[]{1})));
        Post committed = posts.findById(postId).orElseThrow();
        assertFalse(objects.contains(old));
        assertEquals(new HashSet<>(committed.getMediaItems()), objects);
        assertEquals(1L, committed.getVersion());
        System.out.println("JPA_COMMIT refs=" + committed.getMediaItems() + " objects=" + objects);
    }
    @Test void databaseConstraintFailureAtFlushRollsBackNewFiles() {
        RuntimeException failure = assertThrows(RuntimeException.class, () -> service.updatePost(postId,
                PostUpdateDto.builder().title("x".repeat(101)).build(), memberId,
                List.of(new MockMultipartFile("media", "a.png", "image/png", new byte[]{1}))));
        Post restored = posts.findById(postId).orElseThrow();
        assertEquals("기존", restored.getTitle());
        assertEquals(List.of(old), restored.getMediaItems());
        assertEquals(Set.of(old), objects);
        assertEquals(0, new JdbcTemplate(ds).queryForObject("select count(*) from file_cleanup_task", Integer.class));
        System.out.println("JPA_FLUSH_FAILURE type=" + failure.getClass().getSimpleName() + " refs=" + restored.getMediaItems() + " objects=" + objects);
    }
    @Test void repeatedUpdateRequestKeepsOnlyLatestFiles() {
        var files = List.of(new MockMultipartFile("media", "a.png", "image/png", new byte[]{1}));
        service.updatePost(postId, null, memberId, new ArrayList<>(files));
        List<String> first = List.copyOf(posts.findById(postId).orElseThrow().getMediaItems());
        service.updatePost(postId, null, memberId, new ArrayList<>(files));
        List<String> last = posts.findById(postId).orElseThrow().getMediaItems();
        assertNotEquals(first, last);
        assertEquals(new HashSet<>(last), objects);
        assertEquals(1, objects.size());
        System.out.println("JPA_REQUEST_RETRY refs=" + last + " objects=" + objects);
    }
    @Test void simultaneousUpdatesKeepOnlyWinnerFiles() throws Exception {
        var barrier = new CyclicBarrier(2);
        doAnswer(inv -> {
            String url = "https://test.s3.amazonaws.com/" + inv.getArgument(0);
            objects.add(url); barrier.await(10, TimeUnit.SECONDS);
            return CompletableFuture.completedFuture(url);
        }).when(storage).uploadFile(anyString(), any(), any());
        var executor = Executors.newFixedThreadPool(2);
        int succeeded = 0, conflicted = 0;
        try {
            List<Future<?>> attempts = new ArrayList<>();
            for (int i = 0; i < 2; i++) attempts.add(executor.submit(() -> service.updatePost(postId, null, memberId,
                    List.of(new MockMultipartFile("media", "a.png", "image/png", new byte[]{1})))));
            for (Future<?> attempt : attempts) {
                try { attempt.get(15, TimeUnit.SECONDS); succeeded++; }
                catch (ExecutionException ex) {
                    Throwable root = ex.getCause();
                    assertTrue(root instanceof org.springframework.dao.OptimisticLockingFailureException || root instanceof OptimisticLockException,
                            "예상하지 못한 예외: " + root);
                    conflicted++;
                }
            }
            assertEquals(1, succeeded); assertEquals(1, conflicted);
            Post winner = posts.findById(postId).orElseThrow();
            assertEquals(new HashSet<>(winner.getMediaItems()), objects);
            assertEquals(0, new JdbcTemplate(ds).queryForObject("select count(*) from file_cleanup_task", Integer.class));
            System.out.println("JPA_CONCURRENT succeeded=" + succeeded + " conflicted=" + conflicted + " refs=" + winner.getMediaItems() + " objects=" + objects);
        } finally { executor.shutdownNow(); }
    }
}
