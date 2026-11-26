import { LogoutOutlined, UserOutlined } from '@ant-design/icons';
import { useLocation, useNavigate } from '@umijs/max';
import { Button, Layout, Space, Tag, Typography } from 'antd';
import { useCallback } from 'react';
import { matchRouteTitle } from '../../routeMeta';
import { logout } from '../../../services/auth';
import { displayNameOf, readSession } from '../../../session/storage';
import styles from './index.less';

const { Header } = Layout;
const { Title, Text } = Typography;

/**
 * 顶栏：当前页面标题、用户展示与退出。
 * 退出沿用旧版行为：清空旧 token / user 键后回到 /login。不发业务请求。
 */
export default function RightContent() {
  const location = useLocation();
  const navigate = useNavigate();
  const session = readSession();
  const title = matchRouteTitle(location.pathname) ?? 'AI Native ERP';

  const handleLogout = useCallback(() => {
    logout();
    navigate('/login', { replace: true });
  }, [navigate]);

  return (
    <Header className={styles.header}>
      <Title level={3} className={styles.title}>{title}</Title>
      <Space size={12} className={styles.actions}>
        <Tag color="default" className={styles.roleTag}>
          {session.user.role ?? '未标注角色'}
        </Tag>
        <Button type="text" icon={<UserOutlined />} className={styles.userButton} disabled>
          <Text>{displayNameOf(session.user)}</Text>
        </Button>
        <Button type="text" icon={<LogoutOutlined />} onClick={handleLogout}>
          退出
        </Button>
      </Space>
    </Header>
  );
}
