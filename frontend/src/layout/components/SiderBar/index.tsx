import {
  AccountBookOutlined,
  DatabaseOutlined,
  DashboardOutlined,
  ShoppingOutlined,
  TeamOutlined,
  ToolOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { useLocation, useNavigate } from '@umijs/max';
import { Layout, Menu, Typography } from 'antd';
import type { ReactNode } from 'react';
import { useEffect, useState } from 'react';
import AssistantIcon from '../../../components/AssistantIcon';
import { matchMenuKey, menuItems } from '../../routeMeta';
import styles from './index.less';

const { Sider } = Layout;
const { Title } = Typography;

/** 图标只按名字登记，菜单项本身来自路由元数据，URL 与权限不在组件里重复。 */
const ICONS: Record<string, ReactNode> = {
  DashboardOutlined: <DashboardOutlined />,
  ShoppingOutlined: <ShoppingOutlined />,
  DatabaseOutlined: <DatabaseOutlined />,
  TeamOutlined: <TeamOutlined />,
  ToolOutlined: <ToolOutlined />,
  UserOutlined: <UserOutlined />,
  AccountBookOutlined: <AccountBookOutlined />,
  RobotOutlined: <AssistantIcon className={styles.navIcon} size={18} />,
};

export default function SiderBar() {
  const location = useLocation();
  const navigate = useNavigate();
  const [collapsed, setCollapsed] = useState(false);
  const selectedKey = matchMenuKey(location.pathname);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    if (window.innerWidth <= 880) setCollapsed(true);
  }, []);

  return (
    <Sider
      collapsible
      collapsed={collapsed}
      onCollapse={setCollapsed}
      width={222}
      collapsedWidth={72}
      theme="dark"
      className={styles.sider}
    >
      <div className={styles.brand}>
        <span className={styles.brandIconWrap} aria-hidden="true">
          <svg
            className={styles.brandIcon}
            width="24"
            height="24"
            viewBox="0 0 24 24"
            aria-hidden="true"
            focusable="false"
            fill="none"
          >
            <defs>
              <linearGradient id="siderLogoGrad" x1="3" y1="3" x2="21" y2="21" gradientUnits="userSpaceOnUse">
                <stop offset="0%" stopColor="#38bdf8" />
                <stop offset="55%" stopColor="#60a5fa" />
                <stop offset="100%" stopColor="#818cf8" />
              </linearGradient>
            </defs>
            <path
              d="M3 7 12 3l9 4-9 4-9-4Zm0 5 9 4 9-4M3 17l9 4 9-4"
              stroke="url(#siderLogoGrad)"
              strokeWidth="1.75"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
        </span>
        {!collapsed && <Title level={5} className={styles.brandTitle}>AiNativeERP</Title>}
      </div>
      {!collapsed && <div className={styles.section}>业务入口</div>}
      <Menu
        theme="dark"
        mode="inline"
        className={styles.menu}
        selectedKeys={selectedKey ? [selectedKey] : []}
        onClick={({ key }) => navigate(key)}
        items={menuItems.map((item) => ({
          key: item.path,
          icon: item.icon ? ICONS[item.icon] : undefined,
          label: item.name,
        }))}
      />
    </Sider>
  );
}
