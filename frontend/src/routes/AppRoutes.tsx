
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import LoginPage from '../pages/LoginPage';
import SignupPage from '../pages/SignupPage';
import DashboardPage from '../pages/DashboardPage';
import EditorPage from '../pages/EditorPage';
import ProtectedRoute from '../components/ProtectedRoute';
import DocumentSyncRoute from './DocumentSyncRoute';

function AppRoutes() {
  const token = localStorage.getItem('token');

  return (
    <BrowserRouter>
      <Routes>
        <Route
          path="/login"
          element={token ? <Navigate to="/dashboard" replace /> : <LoginPage />}
        />

        <Route
          path="/signup"
          element={token ? <Navigate to="/dashboard" replace /> : <SignupPage />}
        />

        <Route element={<ProtectedRoute />}>
          <Route path="/dashboard" element={<DashboardPage />} />
          <Route path="/editor/:docId" element={<EditorPage />} />

          <Route element={<DocumentSyncRoute />}>
            <Route path="/docs/:docId" element={<EditorPage />} />
          </Route>
        </Route>

        <Route path="*" element={<Navigate to="/login" replace />} />
      </Routes>
    </BrowserRouter>
  );
}

export default AppRoutes;
