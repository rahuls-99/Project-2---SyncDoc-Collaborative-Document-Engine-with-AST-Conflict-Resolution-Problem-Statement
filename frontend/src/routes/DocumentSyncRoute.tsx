
import { useEffect } from 'react';
import { Outlet, useParams } from 'react-router-dom';
import {
  getYDoc,
  destroyYDoc,
} from '../sync/yDocManager';

function DocumentSyncRoute() {
  const { docId } = useParams<{ docId: string }>();

  useEffect(() => {
    if (!docId) {
      return;
    }

    getYDoc(docId);

    return () => {
      destroyYDoc();
    };
  }, [docId]);

  return <Outlet />;
}

export default DocumentSyncRoute;
