package com.eclipse.consistency;

import com.eclipse.domain.s3.controller.ImageAsyncController;
import com.eclipse.domain.s3.service.S3AsyncService;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class ImageDeleteBoundaryTest {
    @Test void managedAndEmptyKeysCannotBypassPostCleanup() {
        var storage = mock(S3AsyncService.class);
        var controller = new ImageAsyncController(storage);
        for (String key : List.of("", " ", "post_images/owner/current", "lecture_videos/owner/current", "post_images\\owner")) {
            assertEquals(403, controller.deleteImage(key).join().getStatusCode().value());
        }
        verifyNoInteractions(storage);
    }
    @Test void standaloneImageUsesOnlyExactKeyDelete() {
        var storage = mock(S3AsyncService.class);
        when(storage.deleteFiles(List.of("one.png"))).thenReturn(CompletableFuture.completedFuture(null));
        var response = new ImageAsyncController(storage).deleteImage("one.png").join();
        assertEquals(200, response.getStatusCode().value());
        verify(storage).deleteFiles(List.of("one.png"));
        verify(storage, never()).deleteFile(anyString());
    }
}
