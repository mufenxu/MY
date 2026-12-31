import { lazy, Suspense, useCallback, useEffect, useState } from 'react';
import { useViewLoad } from './useLatestRequest.js';
import { requestJson } from './api.js';
import {
  LoadingScreen,
  SessionUnavailableScreen,
  ViewLoadingFallback,
  ViewModuleBoundary,
} from './shared.jsx';
import { LoginScreen, NativeChallengeScreen } from './Login.jsx';
import { Dashboard } from './Dashboard.jsx';

const PublicStatusView = lazy(() => import('./PlatformControlViews.jsx').then((module) => ({ default: module.PublicStatusView })));

const RETURN_TO_PATTERN = /^(?:\/apps\/(?:core|exam|campus|iot)(?:\/|$)|\/oauth\/(?:authorize|external-launch)(?:\/|\?|$))/;

// returnTo 来自查询串。先按当前源解析再校验白名单：直接匹配原始字符串
// 会让 /apps/core/../..//evil.com 这类带 .. 的前缀绕过判断。
function safeReturnTo(value) {
  if (!value) return '';
  try {
    const url = new URL(String(value), window.location.origin);
    if (url.origin !== window.location.origin) return '';
    const target = `${url.pathname}${url.search}${url.hash}`;
    return RETURN_TO_PATTERN.test(target) ? target : '';
  } catch {
    return '';
  }
}

function AuthenticatedApp() {
  const [session, setSession] = useState(null);
  const [checkingSession, setCheckingSession] = useState(true);
  const [sessionError, setSessionError] = useState(null);
  const isExternalAuthLogin = window.location.pathname === '/auth/login';

  useEffect(() => {
    if (!isExternalAuthLogin) return undefined;
    const previousTitle = document.title;
    document.title = '统一身份认证';
    return () => {
      document.title = previousTitle;
    };
  }, [isExternalAuthLogin]);

  const finishAuthentication = useCallback((nextSession) => {
    const returnTo = safeReturnTo(new URLSearchParams(window.location.search).get('returnTo'));
    if (nextSession?.authenticated && returnTo) {
      window.location.replace(returnTo);
      return;
    }
    setSession(nextSession);
  }, []);

  const checkSession = useCallback(async () => {
    setCheckingSession(true);
    setSessionError(null);
    try {
      finishAuthentication(await requestJson('/api/auth/status'));
    } catch (error) {
      if (error.status === 401) {
        setSession({ authenticated: false, authDisabled: false, user: null });
      } else {
        setSessionError(error);
      }
    } finally {
      setCheckingSession(false);
    }
  }, [finishAuthentication]);

  useViewLoad(checkSession);

  useEffect(() => {
    if (!session?.authenticated) return undefined;
    function handleSessionEnded() {
      setSession({ authenticated: false, authDisabled: false, user: null });
    }
    window.addEventListener('platform-session-ended', handleSessionEnded);
    return () => window.removeEventListener('platform-session-ended', handleSessionEnded);
  }, [session?.authenticated]);

  if (checkingSession) return <LoadingScreen />;
  if (sessionError) return <SessionUnavailableScreen error={sessionError} onRetry={checkSession} retrying={checkingSession} />;
  if (!session?.authenticated) {
    return <LoginScreen
      onAuthenticated={finishAuthentication}
      totpRequired={session?.totpRequired}
      externalAuth={isExternalAuthLogin}
    />;
  }
  return <Dashboard session={session} onLogout={() => setSession({ authenticated: false, authDisabled: false, totpRequired: Boolean(session.user?.totpEnabled), user: null })} />;
}

export default function App() {
  const [recovering, setRecovering] = useState(() => new URLSearchParams(window.location.hash.slice(1)).has('recover'));
  if (recovering) return <LoginScreen onAuthenticated={() => setRecovering(false)} />;
  if (window.location.pathname === '/console' && new URLSearchParams(window.location.search).has('nativeChallenge')) {
    return <NativeChallengeScreen />;
  }
  if (window.location.pathname === '/status') {
    return <ViewModuleBoundary><Suspense fallback={<ViewLoadingFallback />}><PublicStatusView /></Suspense></ViewModuleBoundary>;
  }
  return <AuthenticatedApp />;
}
