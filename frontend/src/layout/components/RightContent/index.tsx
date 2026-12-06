import {
  DownOutlined,
  LogoutOutlined,
  SearchOutlined,
  SettingOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { useLocation, useNavigate } from '@umijs/max';
import { Avatar, Dropdown, Layout, Typography, message } from 'antd';
import type { MenuProps } from 'antd';
import { useCallback } from 'react';
import { matchRouteTitle } from '../../routeMeta';
import { logout } from '../../../services/auth';
import { displayNameOf, readSession } from '../../../session/storage';
import styles from './index.less';

const { Header } = Layout;
const { Title } = Typography;

/**
 * 顶栏：当前页面标题、全局指令搜索入口、用户下拉菜单与退出。
 * 退出沿用旧版行为：清空旧 token / user 键后回到 /login。不发业务请求。
 */
export default function RightContent() {
  const location = useLocation();
  const navigate = useNavigate();
  const session = readSession();
  const title = matchRouteTitle(location.pathname) ?? 'AI Native ERP';
  const displayName = displayNameOf(session.user);
  const roleName = session.user.role ?? '未标注角色';

  const handleLogout = useCallback(() => {
    logout();
    navigate('/login', { replace: true });
  }, [navigate]);

  const handleOpenCommandPalette = useCallback(() => {
    if (typeof window === 'undefined') return;
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'k', ctrlKey: true, bubbles: true }));
  }, []);

  const menuItems: MenuProps['items'] = [
    {
      key: 'role',
      label: <span className={styles.menuRole}>角色：{roleName}</span>,
      disabled: true,
    },
    {
      key: 'settings',
      icon: <SettingOutlined />,
      label: '个人设置',
      onClick: () => message.info(`当前登录账号：${displayName}（${roleName}）`),
    },
    { type: 'divider' },
    {
      key: 'logout',
      icon: <LogoutOutlined />,
      label: '退出登录',
      danger: true,
      onClick: handleLogout,
    },
  ];

  return (
    <Header className={styles.header}>
      <Title level={3} className={styles.title}>{title}</Title>

      <button
        type="button"
        className={styles.searchTrigger}
        onClick={handleOpenCommandPalette}
        aria-label="自然语言指令 / 搜索"
      >
        <SearchOutlined className={styles.searchIcon} aria-hidden="true" />
        <span className={styles.searchText}>自然语言指令 / 搜索</span>
        <kbd className={styles.searchKbd}>⌘K</kbd>
      </button>

      <div className={styles.actions}>
        <Dropdown menu={{ items: menuItems }} trigger={['click']} placement="bottomRight">
          <button type="button" className={styles.userPill} aria-label={`用户菜单 ${displayName}`}>
            <Avatar size={28} icon={<UserOutlined />} className={styles.avatar} />
            <span className={styles.userName}>{displayName}</span>
            <DownOutlined className={styles.chevron} aria-hidden="true" />
          </button>
        </Dropdown>
      </div>
    </Header>
  );
}
