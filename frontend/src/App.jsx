import { useState, useEffect, useCallback } from 'react';
import { getStoredSession, saveStoredSession, clearStoredSession } from './api/client';
import ToastContainer from './components/ToastContainer';
import AuthPage from './pages/AuthPage';
import CustomerPortal from './pages/CustomerPortal';
import AdminPortal from './pages/AdminPortal';
import './App.css';

export default function App() {
  const [theme, setTheme] = useState(() => localStorage.getItem('corebank_theme') || 'light');
  const [session, setSession] = useState(() => getStoredSession());
  const [toasts, setToasts] = useState([]);

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('corebank_theme', theme);
  }, [theme]);

  const toggleTheme = () => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'));

  const dismissToast = useCallback((id) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const notify = useCallback((type, title, message) => {
    const id = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    setToasts((prev) => [{ id, type, title, message }, ...prev].slice(0, 5));
    setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 5500);
  }, []);

  const handleLoginSuccess = (authPayload) => {
    saveStoredSession(authPayload);
    setSession(authPayload);
    notify('success', 'Signed In', `Welcome back, ${authPayload.user.fullName}.`);
  };

  const handleLogout = () => {
    clearStoredSession();
    setSession(null);
    notify('info', 'Signed Out', 'Your session has been securely terminated.');
  };

  return (
    <>
      <ToastContainer toasts={toasts} onDismiss={dismissToast} />
      {!session ? (
        <AuthPage
          theme={theme}
          onToggleTheme={toggleTheme}
          onLoginSuccess={handleLoginSuccess}
          notify={notify}
        />
      ) : session.user?.role === 'ADMIN' ? (
        <AdminPortal
          session={session}
          theme={theme}
          onToggleTheme={toggleTheme}
          onLogout={handleLogout}
          notify={notify}
        />
      ) : (
        <CustomerPortal
          session={session}
          theme={theme}
          onToggleTheme={toggleTheme}
          onLogout={onLogoutSafe(handleLogout)}
          notify={notify}
        />
      )}
    </>
  );
}

function onLogoutSafe(fn) {
  return () => fn();
}
