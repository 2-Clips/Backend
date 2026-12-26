package com.eclipse.verification;
import com.eclipse.baseline.*;

import com.eclipse.domain.post.entity.Post;
import com.eclipse.domain.member.entity.Member;
import com.eclipse.domain.post.service.*;
import com.eclipse.domain.post.repository.jpa.PostRepository;
import com.eclipse.domain.member.repository.MemberRepository;
import com.eclipse.domain.comment.repository.CommentRepository;
import com.eclipse.domain.post.repository.elasticsearch.*;
import com.eclipse.domain.post.file.*;
import com.eclipse.domain.post.dto.*;
import com.zaxxer.hikari.*;
import jakarta.persistence.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.*;
import org.springframework.mock.web.MockMultipartFile;
import java.lang.reflect.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;

/** 실제 PG/Hikari/Hibernate/저장소/트랜잭션 프록시. Boot 자동 구성과 실제 외부 서비스는 사용하지 않는다. */
final class PgHarness implements AutoCloseable {
    record Seed(Long postId, Long memberId, String url) { }
    final String schema;
    final boolean dropOnClose;
    final boolean split;
    final HikariDataSource pool;
    final MeasuredDataSource ds;
    final JdbcTemplate jdbc, monitor;
    final LocalContainerEntityManagerFactoryBean factory;
    final EntityManagerFactory emf;
    final JpaTransactionManager manager;
    final EntityManager em;
    final PostRepository posts;
    final MemberRepository members;
    final PostFileCleanup cleanup;
    final FileCleanupWorker worker;
    final ControlledStorage storage = new ControlledStorage();
    final PostService service;
    final ReadProbeService reader;
    volatile Consumer<Post> afterFind;

    PgHarness(String url, String username, String password, int size) {
        this(url, username, password, size, "v_" + UUID.randomUUID().toString().replace("-", ""), true, true);
    }
    PgHarness(String url, String username, String password, int size, String schema, boolean create, boolean dropOnClose) {
        this(url,username,password,size,schema,create,dropOnClose,false);
    }
    PgHarness(String url,String username,String password,int size,String schema,boolean create,boolean dropOnClose,boolean split) {
        this.schema = schema; this.dropOnClose = dropOnClose; this.split=split;
        monitor = new JdbcTemplate(new DriverManagerDataSource(url, username, password));
        if (create) monitor.execute("create schema " + schema);
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url); config.setUsername(username); config.setPassword(password);
        config.setSchema(schema); config.setMaximumPoolSize(size); config.setMinimumIdle(size);
        config.setConnectionTimeout(3000); config.setPoolName(schema);
        config.addDataSourceProperty("ApplicationName", schema);
        pool = new HikariDataSource(config); ds = new MeasuredDataSource(pool); jdbc = new JdbcTemplate(ds);
        factory = new LocalContainerEntityManagerFactoryBean(); factory.setDataSource(ds);
        factory.setPackagesToScan("com.eclipse.domain", "com.eclipse.global.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", create ? "create" : "validate", "hibernate.default_schema", schema,
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        if (!split) factory.setPersistenceUnitPostProcessors(unit -> {
            unit.getManagedClassNames().remove(FileCleanupTask.class.getName());
            unit.addManagedClassName(LockedFileCleanupTask.class.getName());
        });
        factory.afterPropertiesSet(); emf = factory.getObject();
        if (split) {
            // Boot 감사 설정을 띄우지 않는 격리 환경에서 create SQL에 필요한 시각을 공급한다.
            var registry=emf.unwrap(org.hibernate.engine.spi.SessionFactoryImplementor.class).getServiceRegistry()
                    .getService(org.hibernate.event.service.spi.EventListenerRegistry.class);
            registry.appendListeners(org.hibernate.event.spi.EventType.PRE_INSERT,(org.hibernate.event.spi.PreInsertEventListener) event -> {
                if(event.getEntity() instanceof com.eclipse.global.entity.BaseTimeEntity base) {
                    var time=java.time.LocalDateTime.now();var names=event.getPersister().getPropertyNames();
                    for(int i=0;i<names.length;i++) if((names[i].equals("createdAt")||names[i].equals("updatedAt"))&&event.getState()[i]==null){
                        event.getState()[i]=time;org.springframework.test.util.ReflectionTestUtils.setField(base,names[i],time);
                    }
                }
                return false;
            });
        }
        manager = new JpaTransactionManager(emf); manager.setDataSource(ds);
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        var repos = new JpaRepositoryFactory(em);
        PostRepository real = repos.getRepository(PostRepository.class);
        posts = (PostRepository) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PostRepository.class}, (proxy, method, args) -> {
            try {
                Object result = method.invoke(real, args);
                if (method.getName().equals("findById") && afterFind != null && result instanceof Optional<?> optional && optional.isPresent()) afterFind.accept((Post) optional.get());
                return result;
            } catch (InvocationTargetException failure) { throw failure.getCause(); }
        });
        members = repos.getRepository(MemberRepository.class);
        cleanup = split ? new PostFileCleanup(jdbc, storage, posts, manager) : new LockedPostFileCleanup(jdbc, storage, posts, manager); worker = new FileCleanupWorker(cleanup);
        storage.measured = ds;
        // 외부 검색만 격리한다. SQL 저장소는 모두 실제 Spring Data JPA 구현이다.
        PostElasticSearchRepository search = (PostElasticSearchRepository) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PostElasticSearchRepository.class},
                (p, m, a) -> m.getName().equals("save") ? a[0] : null);
        PostSearchRepositoryCustom searchCustom = (PostSearchRepositoryCustom) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PostSearchRepositoryCustom.class}, (p,m,a) -> null);
        Object target = split
                ? new PostServiceImpl(cleanup, storage, posts, members, repos.getRepository(CommentRepository.class), search, searchCustom,
                    new PostWriteTransactions(posts,members,cleanup,manager,em))
                : new LockedPostServiceImpl(cleanup,storage,posts,members,repos.getRepository(CommentRepository.class),search,searchCustom);
        ProxyFactory proxy = new ProxyFactory(target); proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        service = (PostService) proxy.getProxy();
        ProxyFactory readProxy = new ProxyFactory(new ReadProbeService(posts));
        readProxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        reader = (ReadProbeService) readProxy.getProxy();
        // 실험 전에 모든 물리 연결을 실제로 빌려 워밍업한다.
        List<java.sql.Connection> warm = new ArrayList<>();
        try { for (int i=0; i<size; i++) warm.add(pool.getConnection()); for (var c:warm) c.close(); }
        catch (java.sql.SQLException failure) { throw new RuntimeException(failure); }
        ds.events.clear();
    }
    Seed seed() {
        return new TransactionTemplate(manager).execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            Member member = Member.builder().name("verification").email(UUID.randomUUID()+"@example.invalid").password("synthetic")
                    .nickName(UUID.randomUUID().toString()).school("test").department("test").studentId("test").createdAt(now).updatedAt(now).build();
            em.persist(member);
            String folder = UUID.randomUUID().toString(); String url = storage.publicUrlForKey("post_images/"+folder+"/old");
            Post post = Post.builder().member(member).title("original").s3Id(folder).mediaItems(List.of(url)).commentsEnabled(true)
                    .createdAt(now).updatedAt(now).build(); em.persist(post); em.flush(); storage.objects.add(url);
            return new Seed(post.getId(), member.getId(), url);
        });
    }
    PostResponseDto update(Seed seed, int files) { return update(seed, files, null); }
    PostResponseDto update(Seed seed, int files, PostUpdateDto dto) {
        var media = new ArrayList<org.springframework.web.multipart.MultipartFile>();
        for(int i=0;i<files;i++) media.add(new MockMultipartFile("media", "same.png", "image/png", new byte[]{1}));
        return service.updatePost(seed.postId, dto, seed.memberId, media);
    }
    PostResponseDto read(Seed seed) { return reader.read(seed.postId); }
    String task(String suffix) {
        String id = UUID.randomUUID().toString(); String key = "post_images/"+UUID.randomUUID()+"/"+suffix;
        String url = storage.publicUrlForKey(key); storage.objects.add(url);
        jdbc.update("insert into file_cleanup_task(id,object_key,url,attempts,state,next_attempt_at) values (?,?,?,0,'READY',CURRENT_TIMESTAMP)", id,key,url);
        return id;
    }
    int tasks() { return jdbc.queryForObject("select count(*) from file_cleanup_task",Integer.class); }
    void drain() { jdbc.update("update file_cleanup_task set next_attempt_at=CURRENT_TIMESTAMP where state='READY'"); cleanup.recoverDue(); }
    Set<String> refs() {
        return new HashSet<>(jdbc.queryForList("select jsonb_array_elements_text(media_items) from post",String.class));
    }
    int pid() { return jdbc.queryForObject("select pg_backend_pid()",Integer.class); }
    TransactionTemplate tx() { return new TransactionTemplate(manager); }
    void validateSchema() {
        var validator = new LocalContainerEntityManagerFactoryBean(); validator.setDataSource(ds);
        validator.setPackagesToScan("com.eclipse.domain", "com.eclipse.global.entity"); validator.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        validator.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.default_schema",schema,
                "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        if (!split) validator.setPersistenceUnitPostProcessors(unit -> {
            unit.getManagedClassNames().remove(FileCleanupTask.class.getName());unit.addManagedClassName(LockedFileCleanupTask.class.getName());
        });
        validator.afterPropertiesSet(); validator.destroy();
    }
    @Override public void close() {
        storage.close(); factory.destroy(); pool.close(); if (dropOnClose) monitor.execute("drop schema " + schema + " cascade");
    }
}
