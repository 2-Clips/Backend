package com.eclipse.verification;

import java.util.concurrent.*;
import java.util.function.Supplier;

/** 실험 전용. Spring 프록시 진입 전에 제한하므로 대기 중 DB 연결을 점유하지 않는다. */
final class AdmissionGate {
    private final Semaphore permits;
    AdmissionGate(int limit) { permits=new Semaphore(limit,true); }
    <T>T execute(Supplier<T> action) {
        boolean acquired=false;
        try {
            acquired=permits.tryAcquire(30,TimeUnit.SECONDS);
            if(!acquired)throw new IllegalStateException("ADMISSION_TIMEOUT");
            return action.get();
        }catch(InterruptedException failure){Thread.currentThread().interrupt();throw new RuntimeException(failure);}
        finally{if(acquired)permits.release();}
    }
}
