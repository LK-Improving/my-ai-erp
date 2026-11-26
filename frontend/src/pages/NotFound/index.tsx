import { Navigate } from '@umijs/max';
import { useSyncExternalStore } from 'react';
import { defaultProtectedPath } from '../../layout/routeMeta';
import { readToken, subscribeSession } from '../../session/storage';

export default function EntryRedirect() {
  const token = useSyncExternalStore(subscribeSession, readToken);
  return <Navigate to={token ? defaultProtectedPath : '/login'} replace />;
}
