package com.eclipse.verification;

import com.eclipse.domain.s3.service.S3AsyncService;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.nio.file.*;

/** 실제 SDK 대신 지연/실패를 제어하는 로컬 파일 저장소. sleep은 이 저장소 계층에만 있다. */
final class ControlledStorage extends S3AsyncService implements AutoCloseable {
    final Set<String> objects = ConcurrentHashMap.newKeySet();
    final ExecutorService io = Executors.newCachedThreadPool();
    final AtomicInteger deleteFailures = new AtomicInteger();
    final AtomicInteger deleting = new AtomicInteger(), maxDeleting = new AtomicInteger(), deleteCalls = new AtomicInteger();
    final Set<Integer> putPids = ConcurrentHashMap.newKeySet();
    volatile long putDelayMs, deleteDelayMs;
    volatile boolean failDelete, failPut;
    volatile RuntimeException deleteException;
    volatile Runnable beforePut, afterPut, afterDelete;
    volatile Path directory;
    volatile MeasuredDataSource measured;
    ControlledStorage() { super(null); }
    @Override public String publicUrlForKey(String key) { return "https://verification.invalid/" + key; }
    @Override public CompletableFuture<String> uploadFile(String key, byte[] bytes, String contentType) {
        if (beforePut != null) beforePut.run();
        int boundPid=measured==null?-1:measured.boundPid();
        if (measured != null) measured.event("PUT_START", boundPid, 0, 0);
        return CompletableFuture.supplyAsync(() -> {
            pause(putDelayMs);
            if (failPut) throw new IllegalStateException("CONTROLLED_PUT_FAILURE");
            objects.add(publicUrlForKey(key));
            write(key, bytes);
            if (afterPut != null) afterPut.run();
            if (measured != null) measured.event("PUT_FINISH", boundPid, 0, 0);
            return publicUrlForKey(key);
        }, io);
    }
    @Override public CompletableFuture<Void> deleteFiles(List<String> keys) {
        int boundPid=measured==null?-1:measured.boundPid();
        if (measured != null) measured.event("DELETE_START", boundPid, 0, 0);
        return CompletableFuture.runAsync(() -> {
            int active = deleting.incrementAndGet(); maxDeleting.accumulateAndGet(active, Math::max);
            try {
                deleteCalls.incrementAndGet(); pause(deleteDelayMs);
                if (deleteException != null) {deleteFailures.incrementAndGet();throw deleteException;}
                if (failDelete) { deleteFailures.incrementAndGet(); if(measured!=null)measured.event("DELETE_FAIL",boundPid,0,0); throw new IllegalStateException("CONTROLLED_DELETE_FAILURE"); }
                for (String key : keys) {
                    objects.remove(publicUrlForKey(key));
                    if (directory != null) try { Files.deleteIfExists(directory.resolve(key)); }
                    catch (java.io.IOException failure) { throw new RuntimeException(failure); }
                }
                if (afterDelete != null) afterDelete.run();
                if (measured != null) measured.event("DELETE_FINISH", boundPid, 0, 0);
            } finally { deleting.decrementAndGet(); }
        }, io);
    }
    void write(String key, byte[] bytes) {
        if (directory != null) try {
            Path file = directory.resolve(key); Files.createDirectories(file.getParent()); Files.write(file, bytes);
        } catch (java.io.IOException failure) { throw new RuntimeException(failure); }
    }
    private static void pause(long millis) {
        try { if (millis > 0) Thread.sleep(millis); }
        catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new RuntimeException(failure); }
    }
    @Override public void close() { io.shutdownNow(); }
}
