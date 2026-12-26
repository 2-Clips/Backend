package com.eclipse.verification;

import java.nio.file.*;
import java.util.*;

/** PostgreSQL 컨테이너와 파일 디렉터리는 그대로 두고 애플리케이션 JVM만 종료한다. */
public class FileRecoveryCrashProbe {
    public static void main(String[] args) throws Exception {
        Properties config=new Properties();try(var in=Files.newInputStream(Path.of(args[0]))){config.load(in);}
        String stage=args[2];
        try(var h=new PgHarness(config.getProperty("url"),config.getProperty("username"),config.getProperty("password"),5,config.getProperty("schema"),!stage.equals("recover"),false)){
            h.storage.directory=Path.of(args[1]);Files.createDirectories(h.storage.directory);
            if(stage.equals("recover")){h.worker.recover();return;}
            if(stage.equals("before-put")||stage.equals("after-put")||stage.equals("after-commit")){
                var seed=h.seed();h.storage.write(seed.url().substring(h.storage.publicUrlForKey("").length()),new byte[]{1});
                if(stage.equals("before-put"))h.storage.beforePut=()->halt(22);
                if(stage.equals("after-put"))h.storage.afterPut=()->halt(23);
                if(stage.equals("after-commit"))h.storage.afterPut=()->h.ds.afterCommit=()->halt(24);
                h.update(seed,1);
            }else{
                String id=h.task("worker-crash");String key=h.jdbc.queryForObject("select object_key from file_cleanup_task where id=?",String.class,id);h.storage.write(key,new byte[]{1});
                if(stage.equals("after-claim")){h.cleanup.claim(id);halt(26);}
                if(stage.equals("after-delete"))h.storage.afterDelete=()->halt(25);
                if(stage.equals("before-job-commit"))h.ds.afterSqlDelete=()->halt(27);
                h.cleanup.process(id);
            }
            throw new IllegalStateException("HALT_NOT_REACHED");
        }
    }
    static void halt(int exit){System.out.println("FILE_RECOVERY_EXIT "+exit);System.out.flush();Runtime.getRuntime().halt(exit);}
}
