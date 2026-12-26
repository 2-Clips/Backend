package com.eclipse.verification;

import com.eclipse.domain.post.dto.PostCreateDto;
import com.eclipse.domain.post.entity.VisibilityType;
import org.springframework.transaction.support.*;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.file.*;
import java.util.*;

/** PostgreSQL은 부모 컨테이너에서 계속 실행되고 애플리케이션 JVM만 비정상 종료된다. */
public class PgCrashProbe {
    public static void main(String[] args) throws Exception {
        var config=new Properties();try(var in=Files.newInputStream(Path.of(args[0]))){config.load(in);}
        String stage=args[2];boolean create=!stage.equals("recover");
        try(var h=new PgHarness(config.getProperty("url"),config.getProperty("username"),config.getProperty("password"),4,config.getProperty("schema"),create,false)){
            h.storage.directory=Path.of(args[1]);Files.createDirectories(h.storage.directory);
            if(stage.equals("recover")){h.cleanup.recoverDue();return;}
            if(stage.equals("upload")){
                var seed=h.seed();h.service.deletePost(seed.postId(),seed.memberId());
                h.storage.afterPut=()->halt(23);
                h.service.createPost(PostCreateDto.builder().title("new").hashtags(Set.of()).mentions(Set.of()).visibility(VisibilityType.PUBLIC).commentsEnabled(true).build(),seed.memberId(),
                        List.of(new MockMultipartFile("media","a.png","image/png",new byte[]{1})));
            }else if(stage.equals("retire")){
                var seed=h.seed();h.storage.write(seed.url().substring(h.storage.publicUrlForKey("").length()),new byte[]{1});
                h.tx().executeWithoutResult(status->{
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){@Override public void afterCommit(){halt(24);}});
                    h.service.deletePost(seed.postId(),seed.memberId());
                });
            }else{
                String id=h.task("delete-before-task-commit");String key=h.jdbc.queryForObject("select object_key from file_cleanup_task where id=?",String.class,id);
                h.storage.write(key,new byte[]{1});h.ds.afterSqlDelete=()->halt(25);h.cleanup.process(id);
            }
            throw new IllegalStateException("HALT_NOT_REACHED");
        }
    }
    static void halt(int code){System.out.println("CRASH_PROBE_HALT stage="+code);System.out.flush();Runtime.getRuntime().halt(code);}
}
