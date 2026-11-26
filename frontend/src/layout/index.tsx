import { Navigate, Outlet, useLocation } from '@umijs/max';
import { Layout } from 'antd';
import { useSyncExternalStore } from 'react';
import { resolveAccessRedirect } from '../access';
import { readToken, subscribeSession } from '../session/storage';
import SiderBar from './components/SiderBar';
import GlobalAiEntry from '../features/assistant/GlobalAiEntry';
import RightContent from './components/RightContent';
import styles from './index.less';

export default function BasicLayout() {
  const location = useLocation();
  const token = useSyncExternalStore(subscribeSession, readToken);
  const redirect = resolveAccessRedirect(location.pathname, location.search, { authenticated: Boolean(token) });
  if (redirect) return <Navigate to={redirect} replace />;

  return (
    <Layout className={styles.root}>
      <SiderBar />
      <Layout className={styles.workspace}>
        <RightContent />
        <Layout.Content id="erp-main" className={styles.content}>
          <Outlet />
        </Layout.Content>
      </Layout>
      {token && <GlobalAiEntry />}
    </Layout>
  );
}
