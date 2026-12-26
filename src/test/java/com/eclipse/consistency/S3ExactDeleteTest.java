package com.eclipse.consistency;

import com.eclipse.domain.s3.service.S3AsyncService;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.*;
import java.util.*;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class S3ExactDeleteTest {
    S3AsyncClient client;
    S3AsyncService storage;
    @BeforeEach void setup() {
        client = mock(S3AsyncClient.class); storage = new S3AsyncService(client);
        ReflectionTestUtils.setField(storage, "bucketName", "test");
    }
    @Test void exactKeyAndMissingObjectAreIdempotent() {
        when(client.deleteObjects(any(DeleteObjectsRequest.class))).thenAnswer(inv -> {
            DeleteObjectsRequest request = inv.getArgument(0);
            assertEquals("test", request.bucket());
            assertEquals(List.of("post_images/owner/one"), request.delete().objects().stream().map(ObjectIdentifier::key).toList());
            return CompletableFuture.completedFuture(DeleteObjectsResponse.builder().build());
        });
        storage.deleteFiles(List.of("post_images/owner/one")).join();
        storage.deleteFiles(List.of("post_images/owner/one")).join();
        verify(client, never()).listObjectVersions(any(ListObjectVersionsRequest.class));
        verify(client, never()).listObjectsV2(any(ListObjectsV2Request.class));
    }
    @Test void httpSuccessWithPerObjectErrorStillFails() {
        when(client.deleteObjects(any(DeleteObjectsRequest.class))).thenReturn(CompletableFuture.completedFuture(
                DeleteObjectsResponse.builder().errors(software.amazon.awssdk.services.s3.model.S3Error.builder()
                        .key("post_images/owner/one").code("AccessDenied").build()).build()));
        CompletionException failure = assertThrows(CompletionException.class, () -> storage.deleteFiles(List.of("post_images/owner/one")).join());
        assertEquals(403, ((S3Exception) failure.getCause()).statusCode());
    }
    @Test void foreignAndMalformedUrlsAreRejected() {
        for (String url : List.of("https://foreign.s3.amazonaws.com/post_images/owner/a",
                "https://test.s3.amazonaws.com/post_images/other/a",
                "https://test.s3.amazonaws.com/post_images/owner/../other/a",
                "https://test.s3.amazonaws.com/post_images/owner/a?x=1")) {
            assertTrue(storage.ownedPostKey(url, "owner").isEmpty(), url);
        }
        assertEquals(Optional.of("post_images/owner/a"), storage.ownedPostKey("https://test.s3.amazonaws.com/post_images/owner/a", "owner"));
    }
}
