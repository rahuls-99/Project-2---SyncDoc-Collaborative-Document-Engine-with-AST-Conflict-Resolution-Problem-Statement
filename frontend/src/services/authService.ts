import api from './api'

const authService = {
  register: async (userData: object) => {
    const response = await api.post('/api/auth/register', userData)
    return response.data
  },

  login: async (credentials: object) => {
    const response = await api.post('/api/auth/login', credentials)

    if (response.data.token) {
      localStorage.setItem('token', response.data.token)
    }

    return response.data
  },

  getCurrentUser: async () => {
    const response = await api.get('/api/auth/me')
    return response.data
  },

  logout: () => {
    localStorage.removeItem('token')
  },
}

export default authService