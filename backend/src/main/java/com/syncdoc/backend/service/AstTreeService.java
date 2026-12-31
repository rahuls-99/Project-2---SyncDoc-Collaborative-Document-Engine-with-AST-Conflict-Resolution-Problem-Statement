package com.syncdoc.backend.service;

import com.syncdoc.backend.entity.DocumentBlock;
import com.syncdoc.backend.repository.DocumentBlockRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AstTreeService {

    private final DocumentBlockRepository blockRepository;

    public AstTreeService(DocumentBlockRepository blockRepository) {
        this.blockRepository = blockRepository;
    }

    public record AstNode(
            DocumentBlock block,
            List<AstNode> children
    ) {}

    @Transactional(readOnly = true)
    public List<AstNode> loadTree(String documentId) {
        List<DocumentBlock> blocks = blockRepository.findAllByDocumentIdOrdered(documentId);
        Map<String, AstNode> nodesById = new LinkedHashMap<>(blocks.size() * 2);
        Map<String, List<AstNode>> childrenByParent = new HashMap<>(blocks.size());

        for (DocumentBlock block : blocks) {
            AstNode node = new AstNode(block, new ArrayList<>());
            nodesById.put(block.getId(), node);

            if (block.getParentBlockId() != null && !block.getParentBlockId().isBlank()) {
                childrenByParent
                        .computeIfAbsent(block.getParentBlockId(), k -> new ArrayList<>())
                        .add(node);
            }
        }

        List<AstNode> roots = new ArrayList<>();
        for (DocumentBlock block : blocks) {
            AstNode node = nodesById.get(block.getId());
            List<AstNode> kids = childrenByParent.get(block.getId());
            if (kids != null && !kids.isEmpty()) {
                node.children().addAll(kids);
            }
            if (block.getParentBlockId() == null || block.getParentBlockId().isBlank() || !nodesById.containsKey(block.getParentBlockId())) {
                roots.add(node);
            }
        }

        return roots;
    }
}
