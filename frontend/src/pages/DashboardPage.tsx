
import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import axios from 'axios';
import documentService, {
  type DocumentSummary,
  type ASTNode,
} from '../services/documentService';

function getErrorMessage(err: unknown): string {
  if (axios.isAxiosError(err)) {
    const status = err.response?.status;
    const backendMessage = err.response?.data?.message;

    if (status === 401) {
      return 'Your session has expired. Please log in again.';
    }

    if (status === 403) {
      return 'You do not have permission to access these documents.';
    }

    if (status === 404) {
      return 'The requested document resource was not found.';
    }

    if (status === 400) {
      return backendMessage || 'Invalid document request.';
    }

    if (!err.response) {
      return 'Network Error: Unable to connect to the backend server.';
    }

    return backendMessage || 'Something went wrong. Please try again.';
  }

  return err instanceof Error
    ? err.message
    : 'An unexpected error occurred.';
}

function DashboardPage() {
  const navigate = useNavigate();

  const [documents, setDocuments] = useState<DocumentSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [title, setTitle] = useState('');
  const [error, setError] = useState('');
  const [createError, setCreateError] = useState('');
  const [deleteError, setDeleteError] = useState('');

  useEffect(() => {
    let isMounted = true;

    async function loadDocuments() {
      try {
        setLoading(true);
        setError('');

        const result = await documentService.getDocuments();

        if (isMounted) {
          setDocuments(result);
        }
      } catch (err) {
        if (isMounted) {
          setError(getErrorMessage(err));
        }
      } finally {
        if (isMounted) {
          setLoading(false);
        }
      }
    }

    loadDocuments();

    return () => {
      isMounted = false;
    };
  }, []);

  async function handleCreateDocument(
    event: React.FormEvent<HTMLFormElement>
  ) {
    event.preventDefault();

    const documentTitle = title.trim();

    if (!documentTitle) {
      setCreateError('Please enter a document title.');
      return;
    }

    try {
      setCreating(true);
      setCreateError('');

      const starterAST: ASTNode = {
        id: 'root',
        type: 'doc',
        children: [],
      };

      const createdDocument = await documentService.createDocument(
        documentTitle,
        starterAST
      );

      setDocuments((previousDocuments) => [
        createdDocument,
        ...previousDocuments,
      ]);

      navigate(`/docs/${encodeURIComponent(createdDocument.docId)}`);
    } catch (err) {
      setCreateError(getErrorMessage(err));
    } finally {
      setCreating(false);
    }
  }

  async function handleDeleteDocument(document: DocumentSummary) {
    const confirmed = window.confirm(
      `Are you sure you want to delete "${document.title}"? This action cannot be undone.`
    );

    if (!confirmed) {
      return;
    }

    try {
      setDeletingId(document.docId);
      setDeleteError('');

      await documentService.deleteDocument(document.docId);

      setDocuments((previousDocuments) =>
        previousDocuments.filter(
          (item) => item.docId !== document.docId
        )
      );
    } catch (err) {
      setDeleteError(getErrorMessage(err));
    } finally {
      setDeletingId(null);
    }
  }

  return (
    <main>
      <h1>SyncDoc Dashboard</h1>
      <p>Welcome to your collaborative workspace.</p>

      <section>
        <h2>Create a New Document</h2>

        <form onSubmit={handleCreateDocument}>
          <label htmlFor="document-title">Document Title</label>

          <input
            id="document-title"
            type="text"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="Enter document title"
            required
          />

          <button type="submit" disabled={creating}>
            {creating ? 'Creating...' : 'New Document'}
          </button>
        </form>

        {createError && <p role="alert">{createError}</p>}
      </section>

      <section>
        <h2>Your Documents</h2>

        {loading && <p>Loading your documents...</p>}

        {error && <p role="alert">{error}</p>}

        {deleteError && <p role="alert">{deleteError}</p>}

        {!loading && !error && documents.length === 0 && (
          <p>
            No documents found. Create your first document to get started.
          </p>
        )}

        {!loading && !error && documents.length > 0 && (
          <ul>
            {documents.map((document) => (
              <li key={document.docId}>
                <h3>{document.title}</h3>
                <p>Document ID: {document.docId}</p>
                <p>Revision: {document.revision}</p>

                <Link to={`/docs/${encodeURIComponent(document.docId)}`}>
                  Open document
                </Link>

                <button
                  type="button"
                  onClick={() => handleDeleteDocument(document)}
                  disabled={deletingId !== null}
                >
                  {deletingId === document.docId
                    ? 'Deleting...'
                    : 'Delete'}
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>
    </main>
  );
}

export default DashboardPage;
