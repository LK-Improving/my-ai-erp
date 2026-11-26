import { LockOutlined, RobotOutlined, UserOutlined } from '@ant-design/icons';
import { useNavigate, useSearchParams } from '@umijs/max';
import { Button, Card, Form, Input, Typography, message } from 'antd';
import { useState } from 'react';
import { resolveSafeRedirectTarget } from '../../access';
import { login } from '../../services/auth';
import { toErrorMessage } from '../../services/request/errors';
import styles from './index.less';

const { Title, Paragraph } = Typography;

type LoginFormValues = { username: string; password: string };

/**
 * 登录页不套后台壳，保留独立的登录表单。
 * 契约沿用 POST /api/auth/login 与 localStorage 的 token / user 键；
 * 目标地址复用 access.ts 的站内校验，不在页面里重复判断。
 * 不展示任何演示账号或口令。
 */
export default function LoginPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const [loading, setLoading] = useState(false);

  const onFinish = async (values: LoginFormValues) => {
    setLoading(true);
    try {
      await login({ username: values.username, password: values.password });
      message.success('登录成功');
      navigate(resolveSafeRedirectTarget(searchParams.get('redirect')), { replace: true });
    } catch (error) {
      message.error(toErrorMessage(error, '登录失败，请检查用户名和密码'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className={styles.root}>
      <Card className={styles.card}>
        <div className={styles.heading}>
          <RobotOutlined className={styles.logo} />
          <Title level={2} className={styles.title}>AI Native ERP</Title>
          <Paragraph className={styles.subtitle}>智能企业资源规划系统</Paragraph>
        </div>
        <Form<LoginFormValues>
          name="login"
          size="large"
          onFinish={onFinish}
          autoComplete="off"
          requiredMark={false}
        >
          <Form.Item name="username" rules={[{ required: true, message: '请输入用户名' }]}>
            <Input prefix={<UserOutlined />} placeholder="用户名" aria-label="用户名" autoComplete="username" />
          </Form.Item>
          <Form.Item name="password" rules={[{ required: true, message: '请输入密码' }]}>
            <Input.Password prefix={<LockOutlined />} placeholder="密码" aria-label="密码" autoComplete="current-password" />
          </Form.Item>
          <Form.Item className={styles.submit}>
            <Button type="primary" htmlType="submit" loading={loading} block size="large">
              登录
            </Button>
          </Form.Item>
        </Form>
      </Card>
    </div>
  );
}
