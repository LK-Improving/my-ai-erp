import { useLocation } from '@umijs/max';
import { useSyncExternalStore } from 'react';
import { isProtectedPath } from '../../layout/routeMeta';
import { readToken, subscribeSession } from '../../session/storage';
import AssistantSidebar from './AssistantSidebar';
import CommandPalette from '../command-palette/CommandPalette';

/** 单一入口挂在后台布局内，继承 Umi 路由上下文。 */
export default function GlobalAiEntry() {
  const location = useLocation();
  const token = useSyncExternalStore(subscribeSession, readToken);
  if (!token) return null;
  if (!isProtectedPath(location.pathname)) return null;
  return (
    <>
      <AssistantSidebar />
      <CommandPalette />
    </>
  );
}
