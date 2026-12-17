import { useState } from 'react';
import { Landmark, Lock, Mail, Phone, User, ShieldCheck, Sun, Moon, CheckCircle2, ArrowRight } from 'lucide-react';
import api, { extractErrorMessage } from '../api/client';

export default function AuthPage({ theme, onToggleTheme, onLoginSuccess, notify }) {
  const [mode, setMode] = useState('LOGIN'); // 'LOGIN' | 'REGISTER'
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fullName, setFullName] = useState('');
  const [phone, setPhone] = useState('');
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const [successMsg, setSuccessMsg] = useState('');

  const switchMode = (nextMode) => {
    setMode(nextMode);
    setErrorMsg('');
    setSuccessMsg('');
    setEmail('');
    setPassword('');
    setFullName('');
    setPhone('');
  };

  const handleLogin = async (e) => {
    e.preventDefault();
    setErrorMsg('');
    setSuccessMsg('');
    if (!email.trim() || !password) {
      setErrorMsg('Please enter both your email address and password.');
      return;
    }

    setLoading(true);
    try {
      const res = await api.post('/auth/login', {
        email: email.trim(),
        password,
      });
      const { token, user } = res.data;
      setEmail('');
      setPassword('');
      onLoginSuccess({ token, user });
    } catch (err) {
      setErrorMsg(extractErrorMessage(err, 'Unable to sign in. Please verify your credentials.'));
    } finally {
      setLoading(false);
    }
  };

  const handleRegister = async (e) => {
    e.preventDefault();
    setErrorMsg('');
    setSuccessMsg('');
    if (!fullName.trim() || !email.trim() || !phone.trim() || password.length < 6) {
      setErrorMsg('Please complete all fields. Password must be at least 6 characters.');
      return;
    }

    setLoading(true);
    try {
      const res = await api.post('/auth/register', {
        fullName: fullName.trim(),
        email: email.trim(),
        phone: phone.trim(),
        password,
      });
      const msg = res.data?.message || 'Registration successful! Please sign in with your credentials.';
      notify('success', 'Customer Registered', msg);
      setMode('LOGIN');
      setEmail('');
      setPassword('');
      setFullName('');
      setPhone('');
      setSuccessMsg(msg);
    } catch (err) {
      setErrorMsg(extractErrorMessage(err, 'Registration failed. Please check your details.'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="auth-wrapper">
      <div className="auth-shell">
        <div className="auth-hero">
          <div>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12 }}>
              <div className="brand-mark">
                <div className="brand-icon">
                  <Landmark size={20} />
                </div>
                <div>
                  <div style={{ fontSize: '1.15rem' }}>CoreBank Enterprise</div>
                  <div style={{ fontSize: '0.72rem', color: '#93c5fd', fontWeight: 600 }}>
                    ACID Transaction &amp; Governance Platform
                  </div>
                </div>
              </div>
              <button
                type="button"
                className="btn btn-sm"
                style={{ background: 'rgba(255,255,255,0.12)', color: '#fff', borderColor: 'rgba(255,255,255,0.2)' }}
                onClick={onToggleTheme}
              >
                {theme === 'dark' ? <><Sun size={14} /> Light</> : <><Moon size={14} /> Dark</>}
              </button>
            </div>

            <h1 style={{ fontSize: '1.85rem', margin: '34px 0 12px', lineHeight: 1.2, letterSpacing: '-0.02em' }}>
              Institutional Banking Operations &amp; Real-Time Ledger Control
            </h1>
            <p style={{ margin: 0, color: '#cbd5e1', fontSize: '0.9rem', lineHeight: 1.6 }}>
              Built on Spring Boot, Spring Security, BCrypt encryption, pessimistic database locking, and MySQL 8.0 ACID transactions.
            </p>

            <div className="auth-feature-list">
              <div className="auth-feature-item">
                <ShieldCheck size={18} color="#60a5fa" style={{ flexShrink: 0, marginTop: 2 }} />
                <div>
                  <strong>Role-Based Access &amp; Account Isolation</strong>
                  <div style={{ color: '#94a3b8', fontSize: '0.8rem' }}>
                    Strict customer-scoped data visibility with JWT authentication and server-side ownership checks.
                  </div>
                </div>
              </div>
              <div className="auth-feature-item">
                <CheckCircle2 size={18} color="#34d399" style={{ flexShrink: 0, marginTop: 2 }} />
                <div>
                  <strong>Account Approval Workflow &amp; Audit Trail</strong>
                  <div style={{ color: '#94a3b8', fontSize: '0.8rem' }}>
                    End-to-end KYC customer verification, account approval governance, and real-time SQL reporting.
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div style={{ fontSize: '0.78rem', color: '#94a3b8', borderTop: '1px solid rgba(255,255,255,0.1)', paddingTop: 14 }}>
            CoreBank Enterprise v2.0 &bull; Encrypted Session Transport &bull; Manual Credential Entry Enforced
          </div>
        </div>

        <div className="auth-form-panel">
          <div className="segmented-tabs">
            <button
              type="button"
              className={`segmented-tab ${mode === 'LOGIN' ? 'active' : ''}`}
              onClick={() => switchMode('LOGIN')}
            >
              <Lock size={15} /> Sign In
            </button>
            <button
              type="button"
              className={`segmented-tab ${mode === 'REGISTER' ? 'active' : ''}`}
              onClick={() => switchMode('REGISTER')}
            >
              <User size={15} /> Create Account
            </button>
          </div>

          <h2 style={{ margin: '0 0 6px', fontSize: '1.4rem', fontWeight: 800 }}>
            {mode === 'LOGIN' ? 'Sign in to your portal' : 'Customer Registration'}
          </h2>
          <p style={{ margin: '0 0 22px', fontSize: '0.86rem', color: 'var(--text-sub)' }}>
            {mode === 'LOGIN'
              ? 'Enter your registered email and password to access your banking dashboard.'
              : 'Register a new customer profile. Your application will be reviewed by an administrator.'}
          </p>

          {successMsg && (
            <div className="alert alert-success" style={{ marginBottom: 16 }}>
              <CheckCircle2 size={17} style={{ flexShrink: 0 }} />
              <span>{successMsg}</span>
            </div>
          )}

          {errorMsg && (
            <div className="alert alert-error" style={{ marginBottom: 16 }}>
              <span>{errorMsg}</span>
            </div>
          )}

          {mode === 'LOGIN' ? (
            <form onSubmit={handleLogin} autoComplete="off">
              <div className="form-group">
                <label className="field-label" htmlFor="login-email-input">
                  <span>Email Address</span>
                </label>
                <div style={{ position: 'relative' }}>
                  <Mail size={16} style={{ position: 'absolute', left: 12, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
                  <input
                    id="login-email-input"
                    name="login_email_manual"
                    type="email"
                    className="input"
                    style={{ paddingLeft: 38 }}
                    placeholder="name@company.com"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    autoComplete="off"
                    required
                  />
                </div>
              </div>

              <div className="form-group">
                <label className="field-label" htmlFor="login-password-input">
                  <span>Password</span>
                </label>
                <div style={{ position: 'relative' }}>
                  <Lock size={16} style={{ position: 'absolute', left: 12, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
                  <input
                    id="login-password-input"
                    name="login_password_manual"
                    type="password"
                    className="input"
                    style={{ paddingLeft: 38 }}
                    placeholder="Enter your password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="new-password"
                    required
                  />
                </div>
              </div>

              <button
                type="submit"
                className="btn btn-primary"
                style={{ width: '100%', padding: 12, marginTop: 6, fontSize: '0.92rem' }}
                disabled={loading}
              >
                {loading ? <span className="spinner" /> : <ArrowRight size={16} />}
                {loading ? 'Authenticating...' : 'Sign In'}
              </button>
            </form>
          ) : (
            <form onSubmit={handleRegister} autoComplete="off">
              <div className="form-group">
                <label className="field-label" htmlFor="reg-name">Full Name</label>
                <div style={{ position: 'relative' }}>
                  <User size={16} style={{ position: 'absolute', left: 12, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
                  <input
                    id="reg-name"
                    type="text"
                    className="input"
                    style={{ paddingLeft: 38 }}
                    placeholder="Enter your full legal name"
                    value={fullName}
                    onChange={(e) => setFullName(e.target.value)}
                    autoComplete="off"
                    required
                  />
                </div>
              </div>

              <div className="form-group">
                <label className="field-label" htmlFor="reg-email">Email Address</label>
                <div style={{ position: 'relative' }}>
                  <Mail size={16} style={{ position: 'absolute', left: 12, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
                  <input
                    id="reg-email"
                    type="email"
                    className="input"
                    style={{ paddingLeft: 38 }}
                    placeholder="Enter your email address"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    autoComplete="off"
                    required
                  />
                </div>
              </div>

              <div className="form-group">
                <label className="field-label" htmlFor="reg-phone">Phone Number</label>
                <div style={{ position: 'relative' }}>
                  <Phone size={16} style={{ position: 'absolute', left: 12, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
                  <input
                    id="reg-phone"
                    type="tel"
                    className="input"
                    style={{ paddingLeft: 38 }}
                    placeholder="10-digit mobile number"
                    value={phone}
                    onChange={(e) => setPhone(e.target.value)}
                    autoComplete="off"
                    required
                  />
                </div>
              </div>

              <div className="form-group">
                <label className="field-label" htmlFor="reg-pass">Password (min 6 characters)</label>
                <div style={{ position: 'relative' }}>
                  <Lock size={16} style={{ position: 'absolute', left: 12, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
                  <input
                    id="reg-pass"
                    type="password"
                    className="input"
                    style={{ paddingLeft: 38 }}
                    placeholder="Create a strong password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="new-password"
                    minLength={6}
                    required
                  />
                </div>
              </div>

              <button
                type="submit"
                className="btn btn-primary"
                style={{ width: '100%', padding: 12, marginTop: 6, fontSize: '0.92rem' }}
                disabled={loading}
              >
                {loading ? <span className="spinner" /> : <User size={16} />}
                {loading ? 'Submitting Registration...' : 'Register Customer Profile'}
              </button>
            </form>
          )}
        </div>
      </div>
    </div>
  );
}
