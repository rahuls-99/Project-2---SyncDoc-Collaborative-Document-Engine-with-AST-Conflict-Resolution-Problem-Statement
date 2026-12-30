package com.syncdoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.syncdoc.backend.dto.RestoreVersionResponse;
import com.syncdoc.backend.entity.DocVersion;
import com.syncdoc.backend.repository.DocVersionRepository;
import com.syncdoc.backend.websocket.LockEventBroadcaster;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class DocVersionServiceTest {

    @Mock
    private DocVersionRepository docVersionRepository;

    @Mock
    private DocQueryService docQueryService;

    @Mock
    private CrdtPersistenceWorker crdtPersistenceWorker;

    @Mock
    private LockEventBroadcaster broadcaster;

    @InjectMocks
    private DocVersionService service;

    @Test
    void restoreThrows404WhenVersionDoesNotBelongToDoc() {
        when(docVersionRepository.findByDocIdAndVersionId("DOC-1", "v-missing"))
                .thenReturn(Optional.empty());

        assertThrows(
                ResponseStatusException.class,
                () -> service.restoreVersion("DOC-1", "v-missing", "rahul@example.com")
        );

        verify(crdtPersistenceWorker, never()).flushOnLastDisconnect("DOC-1");
        verify(broadcaster, never()).broadcastDocumentUpdated(anyString(), anyLong(), anyString());
    }

    @Test
    void restoreCreatesBackupAndForwardVersionAndBroadcasts() {
        DocVersion target = new DocVersion();
        target.setVersionId("v-104");
        target.setDocId("DOC-1");
        target.setVersionNumber(4);
        target.setLabel("Auto-snapshot");
        target.setSnapshotJson("{\"blocks\":[]}");
        target.setCreatedBy("rahul@example.com");
        target.setCreatedAt(Instant.now());

        when(docVersionRepository.findByDocIdAndVersionId("DOC-1", "v-104"))
                .thenReturn(Optional.of(target));
        when(docVersionRepository.findMaxVersionNumber("DOC-1")).thenReturn(4, 5);
        when(docVersionRepository.save(any(DocVersion.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        RestoreVersionResponse res = service.restoreVersion("DOC-1", "v-104", "rahul@example.com");

        assertEquals("v-104", res.restoredFromVersionId());
        assertEquals(6, res.newVersionNumber());
        assertEquals("Restored from v-104", res.label());
        verify(crdtPersistenceWorker).flushOnLastDisconnect("DOC-1");
        verify(broadcaster).broadcastDocumentUpdated("DOC-1", 6L, "rahul@example.com");
    }

    @Test
    void listVersionsRejectsUnauthorizedActor() {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(docQueryService)
                .getDocById("DOC-1");

        assertThrows(
                ResponseStatusException.class,
                () -> service.listVersions("DOC-1", "intruder@example.com", 0, 20)
        );
    }
}
