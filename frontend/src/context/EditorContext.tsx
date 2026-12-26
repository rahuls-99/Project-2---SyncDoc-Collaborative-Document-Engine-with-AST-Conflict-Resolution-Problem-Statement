
import {
  createContext,
  useContext,
  useState,
  type ReactNode,
} from 'react';
import type { DocumentBlock } from '../sync/yDocManager';

interface EditorContextType {
  activeDocId: string | null;
  setActiveDocId: (id: string | null) => void;

  title: string;
  setTitle: (title: string) => void;

  blocks: DocumentBlock[];
  setBlocks: (blocks: DocumentBlock[]) => void;

  loading: boolean;
  setLoading: (loading: boolean) => void;

  saving: boolean;
  setSaving: (saving: boolean) => void;

  error: string;
  setError: (error: string) => void;

  message: string;
  setMessage: (message: string) => void;
}

const EditorContext = createContext<EditorContextType | undefined>(
  undefined,
);

interface EditorProviderProps {
  children: ReactNode;
}

export function EditorProvider({ children }: EditorProviderProps) {
  const [activeDocId, setActiveDocId] = useState<string | null>(null);
  const [title, setTitle] = useState('');
  const [blocks, setBlocks] = useState<DocumentBlock[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');

  return (
    <EditorContext.Provider
      value={{
        activeDocId,
        setActiveDocId,
        title,
        setTitle,
        blocks,
        setBlocks,
        loading,
        setLoading,
        saving,
        setSaving,
        error,
        setError,
        message,
        setMessage,
      }}
    >
      {children}
    </EditorContext.Provider>
  );
}

export function useEditor() {
  const context = useContext(EditorContext);

  if (!context) {
    throw new Error('useEditor must be used inside an EditorProvider.');
  }

  return context;
}
