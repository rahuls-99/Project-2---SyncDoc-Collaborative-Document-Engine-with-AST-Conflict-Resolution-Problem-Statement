
import api from './api';
import {
  hydrateYDocFromAST,
  type ASTNode as YjsASTNode,
} from '../sync/yDocManager';
import type * as Y from 'yjs';

export interface ASTNode {
  id?: string;
  type: string;
  children?: ASTNode[] | null;
  [key: string]: unknown;
}

export interface DocumentPayload {
  title: string;
  content: string;
}

export interface DocumentSummary {
  docId: string;
  title: string;
  ownerUserId: string;
  revision: number;
  createdAt: string;
  updatedAt: string;
}

export interface DocumentResponse extends DocumentSummary {
  ast: ASTNode;
  rawContent: string;
}

export interface VersionSummaryResponse {
  versionId: string;
  versionNumber: number;
  createdBy: string;
  createdAt: string;
  label: string;
}

export interface VersionHistoryPage {
  content: VersionSummaryResponse[];
  empty: boolean;
  first: boolean;
  last: boolean;
  number: number;
  numberOfElements: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface RestoreVersionResponse {
  docId: string;
  restoredFromVersionId: string;
  newVersionId: string;
  newVersionNumber: number;
  label: string;
  restoredAt: string;
}
const documentService = {
  async createDocument(
    title: string,
    astRoot: ASTNode
  ): Promise<DocumentResponse> {
    const response = await api.post('/api/docs', {
      title,
      content: JSON.stringify(astRoot),
    } satisfies DocumentPayload);

    return response.data;
  },

  async getDocuments(): Promise<DocumentSummary[]> {
    const response = await api.get('/api/docs');
    return response.data;
  },

  async getDocument(docId: string): Promise<DocumentResponse> {
    const response = await api.get(
      `/api/docs/${encodeURIComponent(docId)}`
    );

    return response.data;
  },

  async getDocumentVersions(
    docId: string,
    page = 0,
    size = 20
  ): Promise<VersionHistoryPage> {
    const response = await api.get(
      `/api/docs/${encodeURIComponent(docId)}/versions`,
      { params: { page, size } }
    );

    return response.data;
  },

  async restoreDocumentVersion(
    docId: string,
    versionId: string
  ): Promise<RestoreVersionResponse> {
    const response = await api.post(
      `/api/docs/${encodeURIComponent(docId)}/restore/${encodeURIComponent(versionId)}`
    );

    return response.data;
  },
  async loadDocumentIntoYDoc(
    docId: string,
    ydoc: Y.Doc
  ): Promise<DocumentResponse> {
    const document = await this.getDocument(docId);

    if (!document.ast) {
      throw new Error('The server response does not contain a document AST.');
    }

    hydrateYDocFromAST(ydoc, document.ast as YjsASTNode);

    return document;
  },

  async updateDocument(
    docId: string,
    title: string,
    astRoot: ASTNode
  ): Promise<DocumentResponse> {
    const response = await api.put(
      `/api/documents/${encodeURIComponent(docId)}`,
      {
        title,
        content: JSON.stringify(astRoot),
      } satisfies DocumentPayload
    );

    return response.data;
  },

  async deleteDocument(docId: string): Promise<void> {
    await api.delete(
      `/api/documents/${encodeURIComponent(docId)}`
    );
  },

  async exportDocument(
    docId: string,
    format: 'pdf' | 'html',
    etag?: string
  ): Promise<{ blob: Blob | null; etag?: string }> {
    const response = await api.get(
      `/api/docs/${encodeURIComponent(docId)}/export`,
      {
        params: { format },
        responseType: 'blob',
        headers: etag ? { 'If-None-Match': etag } : {},
        validateStatus: (status) =>
          (status >= 200 && status < 300) || status === 304,
      }
    );

    return {
      blob: response.status === 304 ? null : response.data,
      etag: response.headers.etag ?? etag,
    };
  },
  parseDocumentContent(content: string): ASTNode {
    const parsed: unknown = JSON.parse(content);

    if (
      typeof parsed !== 'object' ||
      parsed === null ||
      Array.isArray(parsed)
    ) {
      throw new Error('Invalid document AST: expected a JSON object.');
    }

    return parsed as ASTNode;
  },
};

export default documentService;
