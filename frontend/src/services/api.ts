
import axios from 'axios';

const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL || 'http://localhost:8080',
  headers: {
    'Content-Type': 'application/json',
  },
});

// Attach JWT token to every request.
api.interceptors.request.use((config) => {
  const token = localStorage.getItem('token');

  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }

  return config;
});

// Handle API errors.
api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status;
    const backendMessage = error.response?.data?.message;

    if (status === 401) {
      localStorage.removeItem('token');
      localStorage.removeItem('user');

      if (window.location.pathname !== '/login') {
        window.location.href = '/login';
      }

      error.message =
        backendMessage || 'Your session has expired. Please log in again.';
    } else if (status === 400) {
      error.message =
        backendMessage || 'Invalid document data. Please check your changes.';
    } else if (status === 403) {
      error.message =
        backendMessage || 'You do not have permission to access this resource.';
    } else if (status === 404) {
      error.message =
        backendMessage || 'The requested document or resource was not found.';
    } else if (!error.response) {
      error.message =
        'Network Error: Unable to connect to the backend server.';
    }

    return Promise.reject(error);
  }
);

export default api;
