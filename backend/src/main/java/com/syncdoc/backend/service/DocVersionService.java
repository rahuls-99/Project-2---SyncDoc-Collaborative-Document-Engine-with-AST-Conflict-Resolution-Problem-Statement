package com.syncdoc.backend.service;

import com.syncdoc.backend.dto.RestoreVersionResponse;
import com.syncdoc.backend.dto.VersionSummaryResponse;
import com.syncdoc.backend.entity.DocVersion;
import com.syncdoc.backend.repository.DocVersionRepository;
import com.syncdoc.backend.websocket.LockEventBroadcaster;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DocVersionService {

    private final DocVersionRepository docVersionRepository;
    private final DocQueryService docQueryService;
    private final CrdtPersistenceWorker crdtPersistenceWorker;
    private final LockEventBroadcaster broadcaster;

    public DocVersionService(
            DocVersionRepository docVersionRepository,
            DocQueryService docQueryService,
            CrdtPersistenceWorker crdtPersistenceWorker,
            LockEventBroadcaster broadcaster
    ) {
        this.docVersionRepository = docVersionRepository;
        this.docQueryService = docQueryService;
        this.crdtPersistenceWorker = crdtPersistenceWorker;
        this.broadcaster = broadcaster;
    }

    @Transactional(readOnly = true)
    public Page<VersionSummaryResponse> listVersions(String docId, String actor, int page, int size) {
        docQueryService.getDocById(docId);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        return docVersionRepository
                .findByDocIdOrderByVersionNumberDesc(docId, PageRequest.of(safePage, safeSize))
                .map(v -> new VersionSummaryResponse(
                        v.getVersionId(),
                        v.getVersionNumber(),
                        v.getCreatedBy(),
                        v.getCreatedAt(),
                        v.getLabel()
                ));
    }

    @Transactional
    public DocVersion createSnapshot(String docId, String actor, String label, String snapshotJson) {
        docQueryService.getDocById(docId);
        int nextVersion = docVersionRepository.findMaxVersionNumber(docId) + 1;
        DocVersion version = new DocVersion();
        version.setVersionId("v-" + UUID.randomUUID().toString().substring(0, 8));
        version.setDocId(docId);
        version.setVersionNumber(nextVersion);
        version.setLabel(label);
        version.setSnapshotJson(snapshotJson);
        version.setCreatedBy(actor);
        version.setCreatedAt(Instant.now());
        return docVersionRepository.save(version);
    }

    @Transactional
    public RestoreVersionResponse restoreVersion(String docId, String versionId, String actor) {
        docQueryService.getDocById(docId);

        DocVersion target = docVersionRepository
                .findByDocIdAndVersionId(docId, versionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Version not found"));

        crdtPersistenceWorker.flushOnLastDisconnect(docId);

        createSnapshot(docId, actor, "Backup before restore from " + target.getVersionId(), target.getSnapshotJson());

        String restoreLabel = "Restored from " + target.getVersionId();
        DocVersion restoredEntry = createSnapshot(docId, actor, restoreLabel, target.getSnapshotJson());

        broadcaster.broadcastDocumentUpdated(docId, restoredEntry.getVersionNumber(), actor);

        return new RestoreVersionResponse(
                docId,
                target.getVersionId(),
                restoredEntry.getVersionId(),
                restoredEntry.getVersionNumber(),
                restoredEntry.getLabel(),
                restoredEntry.getCreatedAt()
        );
    }
}
