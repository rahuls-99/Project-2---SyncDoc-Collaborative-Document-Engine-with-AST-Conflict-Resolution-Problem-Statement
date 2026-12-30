package com.syncdoc.backend.service;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.syncdoc.backend.entity.DocUpdate;
import com.syncdoc.backend.repository.DocUpdateRepository;
import com.syncdoc.backend.service.DocUpdatePersistenceService.PendingDelta;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
@ExtendWith(MockitoExtension.class)
class DocUpdatePersistenceServiceTest {
    @Mock
    private DocUpdateRepository docUpdateRepository;
    @InjectMocks
    private DocUpdatePersistenceService service;
    @Test
    void persistBatchSkipsEmptyList() {
        List<DocUpdate> result = service.persistBatch("DOC-1", List.of());
        assertTrue(result.isEmpty());
        verify(docUpdateRepository, never()).saveAll(anyList());
    }
    @Test
    void persistBatchSavesMappedEntities() {
        PendingDelta delta = new PendingDelta(
                new byte[]{1, 2, 3},
                "u1",
                "u1@example.com",
                "s1",
                "req-1",
                Instant.now()
        );
        when(docUpdateRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        List<DocUpdate> saved = service.persistBatch("DOC-1", List.of(delta));
        assertEquals(1, saved.size());
        assertEquals("DOC-1", saved.get(0).getDocId());
        verify(docUpdateRepository).saveAll(anyList());
    }
}