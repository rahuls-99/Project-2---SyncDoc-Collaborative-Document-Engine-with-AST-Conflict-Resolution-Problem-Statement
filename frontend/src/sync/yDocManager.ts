
import * as Y from 'yjs';

export interface ListItem {
  id: string;
  type: 'list_item';
  text: string;
}

export interface DocumentBlock {
  id: string;
  type: string;
  text: string;
  level?: number;
  language?: string;
  content?: unknown;
  children?: unknown[];
  marks?: Array<{
    type: 'bold' | 'italic' | 'code';
    start: number;
    end: number;
  }>;
}

export interface ASTNode {
  id?: string;
  type: string;
  text?: string;
  content?: unknown;
  level?: number;
  language?: string;
  children?: ASTNode[] | null;
  [key: string]: unknown;
}

type YBlock = Y.Map<unknown>;
type YBlockArray = Y.Array<YBlock>;

let activeDoc: Y.Doc | null = null;
let activeDocId: string | null = null;
let activeUndoManager: Y.UndoManager | null = null;

export function getUndoManager(doc: Y.Doc): Y.UndoManager {
  if (activeDoc !== doc) {
    throw new Error('UndoManager requested for an inactive document.');
  }

  if (!activeUndoManager) {
    activeUndoManager = new Y.UndoManager(getBlocksArray(doc), {
      trackedOrigins: new Set([LOCAL_EDITOR_ORIGIN]),
    });
  }

  return activeUndoManager;
}

export function undoDocument(doc: Y.Doc): void {
  getUndoManager(doc).undo();
}

export function redoDocument(doc: Y.Doc): void {
  getUndoManager(doc).redo();
}

export function canUndoDocument(doc: Y.Doc): boolean {
  return getUndoManager(doc).undoStack.length > 0;
}

export function canRedoDocument(doc: Y.Doc): boolean {
  return getUndoManager(doc).redoStack.length > 0;
}

export function destroyUndoManager(): void {
  activeUndoManager?.destroy();
  activeUndoManager = null;
}

function createBlockId(): string {
  return typeof crypto !== 'undefined' && crypto.randomUUID
    ? crypto.randomUUID()
    : `block-${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

function createBlockMap(block: DocumentBlock): YBlock {
  const blockMap = new Y.Map<unknown>();

  blockMap.set('id', block.id);
  blockMap.set('type', block.type);
  blockMap.set('text', block.text);

  if (block.level !== undefined) {
    blockMap.set('level', block.level);
  }

  if (block.language !== undefined) {
    blockMap.set('language', block.language);
  }

  if (block.content !== undefined) {
    blockMap.set('content', block.content);
  }

  if (block.marks !== undefined) {
    blockMap.set('marks', block.marks);
  }

  if (block.children !== undefined) {
    const children = new Y.Array<YBlock>();

    const childMaps = block.children.map((child, index) => {
      if (!child || typeof child !== 'object') {
        throw new Error(`Invalid child node at position ${index}.`);
      }

      const node = child as Record<string, unknown>;

      return createBlockMap({
        id: typeof node.id === 'string' ? node.id : createBlockId(),
        type: typeof node.type === 'string' ? node.type : 'paragraph',
        text:
        typeof node.text === 'string'
          ? node.text
          : typeof node.content === 'string'
            ? node.content
            : typeof node.code === 'string'
              ? node.code
              : '',
        ...(typeof node.level === 'number' ? { level: node.level } : {}),
        ...(typeof node.language === 'string'
          ? { language: node.language }
          : {}),
        ...(node.content !== undefined ? { content: node.content } : {}),
        ...(Array.isArray(node.marks)
          ? { marks: node.marks as DocumentBlock['marks'] }
          : {}),
        ...(Array.isArray(node.children)
          ? { children: node.children }
          : {}),
      });
    });

    if (childMaps.length > 0) {
      children.insert(0, childMaps);
    }

    blockMap.set('children', children);
  }

  return blockMap;
}

function getChildArray(block: YBlock): YBlockArray {
  const existing = block.get('children');

  if (existing instanceof Y.Array) {
    return existing as YBlockArray;
  }

  const children = new Y.Array<YBlock>();

  if (Array.isArray(existing)) {
    const childMaps = existing.map((child, index) => {
      if (!child || typeof child !== 'object') {
        throw new Error(`Invalid child node at position ${index}.`);
      }

      const node = child as Record<string, unknown>;

      return createBlockMap({
        id: typeof node.id === 'string' ? node.id : createBlockId(),
        type: typeof node.type === 'string' ? node.type : 'paragraph',
        text: typeof node.text === 'string' ? node.text : typeof node.content === 'string' ? node.content : typeof node.code === 'string' ? node.code : '',
        ...(typeof node.level === 'number' ? { level: node.level } : {}),
        ...(typeof node.language === 'string'
          ? { language: node.language }
          : {}),
        ...(node.content !== undefined ? { content: node.content } : {}),
        ...(Array.isArray(node.marks)
          ? { marks: node.marks as DocumentBlock['marks'] }
          : {}),
        ...(Array.isArray(node.children)
          ? { children: node.children }
          : {}),
      });
    });

    if (childMaps.length > 0) {
      children.insert(0, childMaps);
    }
  }

  block.set('children', children);
  return children;
}

function findBlock(doc: Y.Doc, blockId: string): YBlock | undefined {
  function search(blocks: YBlockArray): YBlock | undefined {
    for (const block of blocks.toArray()) {
      if (block.get('id') === blockId) {
        return block;
      }

      const children = block.get('children');

      if (children instanceof Y.Array) {
        const found = search(children as YBlockArray);
        if (found) return found;
      }
    }

    return undefined;
  }

  return search(getBlocksArray(doc));
}

function readBlock(block: YBlock): DocumentBlock {
  const childrenValue = block.get('children');

  let children: unknown[] | undefined;

  if (childrenValue instanceof Y.Array) {
    children = (childrenValue as YBlockArray)
      .toArray()
      .map((child) => readBlock(child));
  } else if (Array.isArray(childrenValue)) {
    children = childrenValue.map((child) => {
      if (!child || typeof child !== 'object') return child;

      const node = child as Record<string, unknown>;

      return {
        ...node,
        ...(Array.isArray(node.children)
          ? {
              children: node.children.map((nested) => {
                if (!nested || typeof nested !== 'object') return nested;
                return readPlainASTNode(nested as Record<string, unknown>);
              }),
            }
          : {}),
      };
    });
  }

  return {
    id: String(block.get('id') ?? ''),
    type: String(block.get('type') ?? 'paragraph'),
    text: String(block.get('text') ?? ''),
    ...(block.get('level') !== undefined
      ? { level: Number(block.get('level')) }
      : {}),
    ...(block.get('language') !== undefined
      ? { language: String(block.get('language')) }
      : {}),
    ...(block.get('content') !== undefined
      ? { content: block.get('content') }
      : {}),
    ...(Array.isArray(block.get('marks'))
      ? { marks: block.get('marks') as DocumentBlock['marks'] }
      : {}),
    ...(children !== undefined ? { children } : {}),
  };
}

function readPlainASTNode(node: Record<string, unknown>): Record<string, unknown> {
  return {
    ...node,
    ...(Array.isArray(node.children)
      ? {
          children: node.children.map((child) => {
            if (!child || typeof child !== 'object') return child;
            return readPlainASTNode(child as Record<string, unknown>);
          }),
        }
      : {}),
  };
}
export function getYDoc(docId: string): Y.Doc {
  if (!docId.trim()) {
    throw new Error('A valid document ID is required.');
  }

  if (activeDoc && activeDocId === docId) {
    return activeDoc;
  }

  if (activeDoc) {
    destroyUndoManager();
    activeDoc.destroy();
  }

  activeDoc = new Y.Doc();
  activeDocId = docId;

  activeDoc.getArray<YBlock>('blocks');
  activeDoc.getMap<unknown>('metadata').set('docId', docId);
  getUndoManager(activeDoc);

  return activeDoc;
}

export function getBlocksArray(doc: Y.Doc): YBlockArray {
  return doc.getArray<YBlock>('blocks');
}

export function addBlock(doc: Y.Doc, block: DocumentBlock): void {
  doc.transact(() => {
    getBlocksArray(doc).push([createBlockMap(block)]);
  }, LOCAL_EDITOR_ORIGIN);
}

export function addBlockAt(
  doc: Y.Doc,
  index: number,
  block: DocumentBlock
): void {
  const blocks = getBlocksArray(doc);
  const safeIndex = Math.max(0, Math.min(index, blocks.length));

  doc.transact(() => {
    blocks.insert(safeIndex, [createBlockMap(block)]);
  }, LOCAL_EDITOR_ORIGIN);
}

export function addParagraph(doc: Y.Doc): void {
  addBlock(doc, {
    id: createBlockId(),
    type: 'paragraph',
    text: '',
  });
}

export function addHeading(doc: Y.Doc, level = 1): void {
  addBlock(doc, {
    id: createBlockId(),
    type: 'heading',
    text: '',
    level,
  });
}

export function addCodeBlock(
  doc: Y.Doc,
  language = 'javascript'
): void {
  addBlock(doc, {
    id: createBlockId(),
    type: 'code_block',
    text: '',
    language,
    children: [],
  });
}

export function updateBlockLanguage(
  doc: Y.Doc,
  blockId: string,
  language: string
): void {
  const block = findBlock(doc, blockId);

  if (!block || block.get('type') !== 'code_block') {
    throw new Error('Code block not found.');
  }

  doc.transact(() => {
    block.set('language', language);
  }, LOCAL_EDITOR_ORIGIN);
}

export function addBulletList(doc: Y.Doc): void {
  addBlock(doc, {
    id: createBlockId(),
    type: 'bullet_list',
    text: '',
    children: [
      {
        id: createBlockId(),
        type: 'list_item',
        text: '',
      },
    ],
  });
}

export function addListItem(doc: Y.Doc, blockId: string): void {
  const block = findBlock(doc, blockId);

  if (!block || block.get('type') !== 'bullet_list') {
    throw new Error('Bullet list not found.');
  }

  const items = getChildArray(block);

  doc.transact(() => {
    items.push([
      createBlockMap({
        id: createBlockId(),
        type: 'list_item',
        text: '',
      }),
    ]);
  }, LOCAL_EDITOR_ORIGIN);
}

export function updateListItem(
  doc: Y.Doc,
  blockId: string,
  itemId: string,
  text: string
): void {
  const block = findBlock(doc, blockId);

  if (!block || block.get('type') !== 'bullet_list') {
    throw new Error('Bullet list not found.');
  }

  const items = getChildArray(block);
  const item = items.toArray().find(
    (entry) => entry.get('id') === itemId
  );

  if (!item) {
    throw new Error('List item not found.');
  }

  doc.transact(() => {
    item.set('text', text);
  }, LOCAL_EDITOR_ORIGIN);
}

export function updateBlockLevel(
  doc: Y.Doc,
  blockId: string,
  level: number
): void {
  if (![1, 2, 3].includes(level)) {
    throw new Error('Heading level must be 1, 2, or 3.');
  }

  const block = findBlock(doc, blockId);

  if (!block) {
    throw new Error(`Block not found: ${blockId}`);
  }

  if (block.get('type') !== 'heading') {
    throw new Error('Only heading blocks can have a heading level.');
  }

  doc.transact(() => {
    block.set('level', level);
  }, LOCAL_EDITOR_ORIGIN);
}
export function deleteListItem(
  doc: Y.Doc,
  blockId: string,
  itemId: string
): void {
  const block = findBlock(doc, blockId);

  if (!block || block.get('type') !== 'bullet_list') {
    throw new Error('Bullet list not found.');
  }

  const items = getChildArray(block);
  const index = items.toArray().findIndex(
    (item) => item.get('id') === itemId
  );

  if (index === -1) {
    throw new Error('List item not found.');
  }

  if (items.length <= 1) {
    deleteBlock(doc, blockId);
    return;
  }

  doc.transact(() => {
    items.delete(index, 1);
  }, LOCAL_EDITOR_ORIGIN);
}
export function addBlockAfter(
  doc: Y.Doc,
  blockId: string,
  type: 'paragraph' | 'heading' | 'code_block' | 'bullet_list'
): void {
  function findParentArray(
    blocks: YBlockArray
  ): { array: YBlockArray; index: number } | undefined {
    const items = blocks.toArray();

    for (let index = 0; index < items.length; index += 1) {
      const block = items[index];

      if (block.get('id') === blockId) {
        return { array: blocks, index };
      }

      const children = block.get('children');

      if (children instanceof Y.Array) {
        const found = findParentArray(children as YBlockArray);
        if (found) return found;
      }
    }

    return undefined;
  }

  const location = findParentArray(getBlocksArray(doc));

  if (!location) {
    throw new Error(`Block not found: ${blockId}`);
  }

  const newBlock: DocumentBlock = {
    id: createBlockId(),
    type,
    text: '',
    ...(type === 'heading' ? { level: 2 } : {}),
    ...(type === 'code_block' ? { language: 'javascript' } : {}),
    ...(type === 'code_block' ? { children: [] } : {}),
    ...(type === 'bullet_list'
      ? {
          children: [
            {
              id: createBlockId(),
              type: 'list_item',
              text: '',
            },
          ],
        }
      : {}),
  };

  doc.transact(() => {
    location.array.insert(location.index + 1, [createBlockMap(newBlock)]);
  }, LOCAL_EDITOR_ORIGIN);
}
function findBlockLocation(
  blocks: YBlockArray,
  blockId: string
): { array: YBlockArray; index: number; block: YBlock } | undefined {
  const items = blocks.toArray();

  for (let index = 0; index < items.length; index += 1) {
    const block = items[index];

    if (block.get('id') === blockId) {
      return { array: blocks, index, block };
    }

    const children = block.get('children');

    if (children instanceof Y.Array) {
      const found = findBlockLocation(children as YBlockArray, blockId);
      if (found) return found;
    }
  }

  return undefined;
}

export function splitBlockAt(
  doc: Y.Doc,
  blockId: string,
  cursorOffset: number
): string | null {
  const location = findBlockLocation(getBlocksArray(doc), blockId);
  if (!location) return null;

  const { block, array, index } = location;
  const type = block.get('type');

  if (type !== 'paragraph' && type !== 'heading') return null;

  const text = typeof block.get('text') === 'string'
    ? block.get('text') as string
    : '';

  const offset = Math.max(0, Math.min(cursorOffset, text.length));
  const firstText = text.slice(0, offset);
  const secondText = text.slice(offset);
  const newBlockId = createBlockId();

  doc.transact(() => {
    block.set('text', firstText);

    const newBlock: DocumentBlock = {
      id: newBlockId,
      type: type as string,
      text: secondText,
      ...(typeof block.get('level') === 'number'
        ? { level: block.get('level') as number }
        : {}),
    };

    array.insert(index + 1, [createBlockMap(newBlock)]);
  }, LOCAL_EDITOR_ORIGIN);

  return newBlockId;
}

export function mergeWithPreviousParagraph(
  doc: Y.Doc,
  blockId: string
): { blockId: string; cursorOffset: number } | null {
  const location = findBlockLocation(getBlocksArray(doc), blockId);
  if (!location || location.index === 0) return null;

  const { array, index, block } = location;
  const previousBlock = array.get(index - 1);

  if (
    block.get('type') !== 'paragraph' ||
    previousBlock.get('type') !== 'paragraph'
  ) {
    return null;
  }

  const previousText = typeof previousBlock.get('text') === 'string'
    ? previousBlock.get('text') as string
    : '';
  const currentText = typeof block.get('text') === 'string'
    ? block.get('text') as string
    : '';

  doc.transact(() => {
    previousBlock.set('text', previousText + currentText);
    array.delete(index, 1);
  }, LOCAL_EDITOR_ORIGIN);

  return {
    blockId: String(previousBlock.get('id')),
    cursorOffset: previousText.length,
  };
}
export function updateBlockText(
  doc: Y.Doc,
  blockId: string,
  text: string
): void {
  const block = findBlock(doc, blockId);

  if (!block) {
    throw new Error(`Block not found: ${blockId}`);
  }

  doc.transact(() => {
    block.set('text', text);
  }, LOCAL_EDITOR_ORIGIN);
}

export function updateBlockMarks(
  doc: Y.Doc,
  blockId: string,
  marks: NonNullable<DocumentBlock['marks']>
): void {
  const block = findBlock(doc, blockId);

  if (!block) {
    throw new Error(`Block not found: ${blockId}`);
  }

  doc.transact(() => {
    block.set('marks', marks);
  }, LOCAL_EDITOR_ORIGIN);
}

export function updateBlockType(
  doc: Y.Doc,
  blockId: string,
  type: string,
  level?: number
): void {
  const block = findBlock(doc, blockId);

  if (!block) {
    throw new Error(`Block not found: ${blockId}`);
  }

  doc.transact(() => {
    block.set('type', type);

    if (type === 'heading') {
      block.set('level', level ?? 1);
    } else {
      block.delete('level');
    }

    if (type !== 'code_block') {
      block.delete('language');
    }

    if (type === 'bullet_list' || type === 'code_block') {
      getChildArray(block);
    } else {
      block.delete('children');
    }
  }, LOCAL_EDITOR_ORIGIN);
}
export function deleteBlock(doc: Y.Doc, blockId: string): void {
  function removeFrom(blocks: YBlockArray): boolean {
    const items = blocks.toArray();

    for (let index = 0; index < items.length; index += 1) {
      const block = items[index];

      if (block.get('id') === blockId) {
        blocks.delete(index, 1);
        return true;
      }

      const children = block.get('children');

      if (children instanceof Y.Array) {
        if (removeFrom(children as YBlockArray)) {
          return true;
        }
      }
    }

    return false;
  }

  let removed = false;
  doc.transact(() => {
    removed = removeFrom(getBlocksArray(doc));
  }, LOCAL_EDITOR_ORIGIN);

  if (!removed) {
    throw new Error(`Block not found: ${blockId}`);
  }
}

export function moveBlock(
  doc: Y.Doc,
  blockId: string,
  direction: -1 | 1
): void {
  const rootBlocks = getBlocksArray(doc);

  function findParentArray(
    blocks: YBlockArray
  ): { array: YBlockArray; index: number; block: YBlock } | undefined {
    const items = blocks.toArray();

    for (let index = 0; index < items.length; index += 1) {
      const block = items[index];

      if (block.get('id') === blockId) {
        return { array: blocks, index, block };
      }

      const children = block.get('children');

      if (children instanceof Y.Array) {
        const found = findParentArray(children as YBlockArray);
        if (found) return found;
      }
    }

    return undefined;
  }

  const location = findParentArray(rootBlocks);

  if (!location) return;

  const { array, index, block } = location;
  const newIndex = index + direction;

  if (newIndex < 0 || newIndex >= array.length) return;

  // Clone the block so its nested Yjs data is preserved.
  const movedBlock = createBlockMap(readBlock(block));

  doc.transact(() => {
    array.delete(index, 1);
    array.insert(newIndex, [movedBlock]);
  }, LOCAL_EDITOR_ORIGIN);
}
export function hydrateYDocFromAST(
  doc: Y.Doc,
  astRoot: ASTNode,
  force = false
): void {
  if (
    !astRoot ||
    typeof astRoot !== 'object' ||
    !Array.isArray(astRoot.children)
  ) {
    throw new Error('Invalid document AST: expected root children array.');
  }

  const blocks = getBlocksArray(doc);
  const metadata = doc.getMap<unknown>('metadata');

  // Prevent repeated hydration, including empty documents.
  if (metadata.get('initialized') === true && !force) {
    return;
  }

  const newBlocks = astRoot.children.map((node, index) => {
    if (!node || typeof node.type !== 'string') {
      throw new Error(`Invalid AST block at position ${index}.`);
    }

    return createBlockMap({
      id: node.id || `block-${index}`,
      type: node.type,
      text:
        typeof node.text === 'string'
          ? node.text
          : typeof node.content === 'string'
            ? node.content
            : typeof node.code === 'string'
              ? node.code
              : '',
      ...(node.level !== undefined ? { level: node.level } : {}),
      ...(node.language !== undefined
        ? { language: node.language }
        : {}),
      ...(node.content !== undefined ? { content: node.content } : {}),
      ...(Array.isArray(node.marks)
        ? { marks: node.marks as DocumentBlock['marks'] }
        : {}),
      ...(Array.isArray(node.children)
        ? { children: node.children }
        : {}),
    });
  });

  doc.transact(() => {
    if (blocks.length > 0) {
      blocks.delete(0, blocks.length);
    }

    if (newBlocks.length > 0) {
      blocks.push(newBlocks);
    }

    metadata.set('initialized', true);
  });
}

export function getDocumentBlocks(doc: Y.Doc): DocumentBlock[] {
  return getBlocksArray(doc)
    .toArray()
    .map((block) => readBlock(block));
}

function documentBlockToAST(block: DocumentBlock): ASTNode {
  return {
    id: block.id,
    type: block.type,
    ...(block.type === 'bullet_list' || block.type === 'code_block'
      ? {}
      : {
          text:
            typeof block.text === 'string' && block.text.trim().length > 0
              ? block.text
              : '',
        }),
    ...(block.level !== undefined ? { level: block.level } : {}),
    ...(block.language !== undefined ? { language: block.language } : {}),
    ...(block.content !== undefined ? { content: block.content } : {}),
    ...(block.marks !== undefined ? { marks: block.marks } : {}),
    ...(block.children !== undefined
      ? {
          children: (block.children as DocumentBlock[]).map(
            documentBlockToAST
          ),
        }
      : {}),
    ...(block.type === 'code_block' ? { code: block.text } : {}),
  };
}

export function getASTFromYDoc(doc: Y.Doc): ASTNode {
  return {
    id: 'root',
    type: 'doc',
    children: getDocumentBlocks(doc).map(documentBlockToAST),
  };
}
export function destroyYDoc(): void {
  if (activeDoc) {
    destroyUndoManager();
    activeDoc.destroy();
    activeDoc = null;
    activeDocId = null;
  }
}















export const LOCAL_EDITOR_ORIGIN = 'local-editor';
export const REMOTE_UPDATE_ORIGIN = 'remote';

export function subscribeToYDocUpdates(
  doc: Y.Doc,
  handler: (update: Uint8Array, origin: unknown) => void,
): () => void {
  const listener = (update: Uint8Array, origin: unknown) => {
    handler(update, origin);
  };

  doc.on('update', listener);
  return () => doc.off('update', listener);
}

export function applyRemoteYDocUpdate(
  doc: Y.Doc,
  update: Uint8Array,
): void {
  Y.applyUpdate(doc, update, REMOTE_UPDATE_ORIGIN);
}

export function encodeYDocState(doc: Y.Doc): Uint8Array {
  return Y.encodeStateAsUpdate(doc);
}


export function encodeYDocStateVector(doc: Y.Doc): Uint8Array {
  return Y.encodeStateVector(doc);
}

export function encodeYDocChangesSince(
  doc: Y.Doc,
  stateVector: Uint8Array,
): Uint8Array {
  return Y.encodeStateAsUpdate(doc, stateVector);
}