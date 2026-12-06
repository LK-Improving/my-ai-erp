import { LockOutlined, UserOutlined } from '@ant-design/icons';
import { useNavigate, useSearchParams } from '@umijs/max';
import { Button, Checkbox, Form, Input, Typography, message } from 'antd';
import { useState } from 'react';
import { resolveSafeRedirectTarget } from '../../access';
import { login } from '../../services/auth';
import { toErrorMessage } from '../../services/request/errors';
import styles from './index.less';

const { Title, Paragraph } = Typography;

type LoginFormValues = {
  username: string;
  password: string;
  remember?: boolean;
};

/** 频谱点阵柱高分布（百分比高度，视觉还原设计图右侧点阵图） */
const SPECTRUM_COLUMNS = [
  4, 6, 5, 8, 6, 9, 7, 5, 10, 7, 11, 8, 6, 9, 12, 9, 7, 10, 8, 6, 9, 11, 7, 5, 8, 6, 5, 4,
];

function BrainCircuitIcon() {
  return (
    <svg
      className={styles.brandIcon}
      viewBox="0 0 40 40"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
    >
      <defs>
        <linearGradient id="erpBrainGrad" x1="4" y1="4" x2="36" y2="36" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#60a5fa" />
          <stop offset="50%" stopColor="#818cf8" />
          <stop offset="100%" stopColor="#38bdf8" />
        </linearGradient>
      </defs>
      {/* 左半球轮廓 */}
      <path
        d="M19.5 8.5C16.2 8.5 13.8 10.2 13.1 12.6C10.5 13 8.5 15.2 8.5 17.9C8.5 19.6 9.3 21.1 10.6 22.1C9.9 23.2 9.6 24.5 9.9 25.9C10.4 28.4 12.6 30.2 15.2 30.2C16.3 31.3 17.8 31.9 19.5 31.9V8.5Z"
        stroke="url(#erpBrainGrad)"
        strokeWidth="1.6"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      {/* 右半球轮廓 */}
      <path
        d="M20.5 8.5C23.8 8.5 26.2 10.2 26.9 12.6C29.5 13 31.5 15.2 31.5 17.9C31.5 19.6 30.7 21.1 29.4 22.1C30.1 23.2 30.4 24.5 30.1 25.9C29.6 28.4 27.4 30.2 24.8 30.2C23.7 31.3 22.2 31.9 20.5 31.9V8.5Z"
        stroke="url(#erpBrainGrad)"
        strokeWidth="1.6"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      {/* 内部电路连线与节点 */}
      <path
        d="M15 15.5H17.5V19.5H13.5M14.5 24.5H17.5V27.5M25 15.5H22.5V19.5H26.5M25.5 24.5H22.5V27.5"
        stroke="url(#erpBrainGrad)"
        strokeWidth="1.35"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <circle cx="15" cy="15.5" r="1.3" fill="#60a5fa" />
      <circle cx="13.5" cy="19.5" r="1.3" fill="#38bdf8" />
      <circle cx="14.5" cy="24.5" r="1.3" fill="#818cf8" />
      <circle cx="25" cy="15.5" r="1.3" fill="#60a5fa" />
      <circle cx="26.5" cy="19.5" r="1.3" fill="#38bdf8" />
      <circle cx="25.5" cy="24.5" r="1.3" fill="#818cf8" />
    </svg>
  );
}

function FeishuIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path d="M4.2 5.4L12.1 10.6L10.3 14.3L3.5 9.2C3.1 8.9 3 8.3 3.2 7.8L4.2 5.4Z" fill="#00D6B9" />
      <path d="M20.3 6.2L11.4 13.7L12.8 18.6L19.9 12.1C20.5 11.6 20.8 10.8 20.7 10L20.3 6.2Z" fill="#3370FF" />
      <path d="M4.8 11.7L12.8 18.6L10.9 19.6C10.1 20 9.2 19.9 8.5 19.3L4.4 15.7C3.8 15.2 3.7 14.3 4 13.6L4.8 11.7Z" fill="#1456F0" />
    </svg>
  );
}

function DingTalkIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <circle cx="12" cy="12" r="10" fill="#1890FF" />
      <path
        d="M16.9 10.2C16.3 9.9 14.2 9.4 12.9 9.1L14.5 7.4C14.8 7.1 14.6 6.6 14.1 6.7C11.9 7.1 8.8 8.2 7.2 9.4C6.9 9.7 7 10.2 7.4 10.4L10.2 11.4L9.2 13.1C9 13.4 9.2 13.8 9.6 13.9L11.5 14.2L10.5 17.5C10.4 17.9 10.9 18.2 11.2 17.9L15.8 13.3C16.1 13 15.9 12.5 15.5 12.4L13.6 12L17 11.1C17.4 10.9 17.3 10.4 16.9 10.2Z"
        fill="#FFFFFF"
      />
    </svg>
  );
}

/**
 * 登录页不套后台壳，采用左右分栏暗亮撞色设计。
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

  const handleForgotPassword = () => {
    message.info('请联系系统管理员重置账号密码');
  };

  const handleThirdPartyLogin = (provider: string) => {
    message.info(`${provider}单点登录暂未开通，请使用账号密码登录`);
  };

  return (
    <div className={styles.root}>
      {/* 左侧暗夜科技视觉区 */}
      <section className={styles.heroPanel} aria-label="AI Native ERP 品牌展示">
        {/* 背景氛围光斑与科技网格 */}
        <div className={styles.glowTopRight} aria-hidden="true" />
        <div className={styles.glowBottomLeft} aria-hidden="true" />
        <div className={styles.glowCenter} aria-hidden="true" />
        <div className={styles.gridOverlay} aria-hidden="true" />

        {/* 背景隐约浮层剪影，增强空间纵深 */}
        <div className={styles.ghostLayerLeft} aria-hidden="true">
          <div className={styles.ghostTitle}>Dashboard</div>
          <div className={styles.ghostBar} style={{ width: '72%' }} />
          <div className={styles.ghostBar} style={{ width: '54%' }} />
        </div>
        <div className={styles.ghostLayerRight} aria-hidden="true">
          <div className={styles.ghostLine} />
          <div className={styles.ghostLine} style={{ width: '65%' }} />
          <div className={styles.ghostLine} style={{ width: '80%' }} />
        </div>

        {/* 左上角品牌标识 */}
        <header className={styles.brandHeader}>
          <BrainCircuitIcon />
          <span className={styles.brandName}>AI Native ERP</span>
        </header>

        {/* 居中标语与 AI Copilot 实时毛玻璃卡片 */}
        <div className={styles.heroContent}>
          <h1 className={styles.heroSlogan}>
            让业务流程自己思考，
            <br />
            从被动记录走向主动决策
          </h1>

          <div className={styles.copilotCard}>
            <div className={styles.statusPill}>
              <span className={styles.statusDot} aria-hidden="true" />
              <span className={styles.statusLabel}>AI Copilot</span>
              <span className={styles.statusSep}>·</span>
              <span className={styles.statusOnline}>实时在线</span>
              <span className={styles.statusBolt} aria-hidden="true">⚡</span>
            </div>

            <div className={styles.reportBox}>
              {/* 数据可视化图表区：左侧平滑波形 + 右侧点阵频谱 */}
              <div className={styles.chartsRow} aria-hidden="true">
                <div className={styles.waveChart}>
                  <svg viewBox="0 0 210 64" fill="none" preserveAspectRatio="none">
                    <defs>
                      <linearGradient id="waveLineGrad" x1="0" y1="0" x2="210" y2="0" gradientUnits="userSpaceOnUse">
                        <stop offset="0%" stopColor="#60a5fa" stopOpacity="0.25" />
                        <stop offset="45%" stopColor="#93c5fd" stopOpacity="0.95" />
                        <stop offset="65%" stopColor="#a78bfa" stopOpacity="1" />
                        <stop offset="100%" stopColor="#60a5fa" stopOpacity="0.2" />
                      </linearGradient>
                      <linearGradient id="waveAreaGrad" x1="0" y1="10" x2="0" y2="64" gradientUnits="userSpaceOnUse">
                        <stop offset="0%" stopColor="#60a5fa" stopOpacity="0.32" />
                        <stop offset="100%" stopColor="#1e3a8a" stopOpacity="0" />
                      </linearGradient>
                    </defs>
                    <line x1="112" y1="14" x2="112" y2="62" stroke="rgba(147, 197, 253, 0.35)" strokeWidth="1" />
                    <path
                      d="M4 50 C 26 50, 34 38, 52 40 C 70 42, 84 48, 96 36 C 105 26, 108 16, 112 16 C 118 16, 124 38, 138 42 C 154 46, 168 34, 184 39 C 194 42, 200 46, 206 46 L 206 64 L 4 64 Z"
                      fill="url(#waveAreaGrad)"
                    />
                    <path
                      d="M4 50 C 26 50, 34 38, 52 40 C 70 42, 84 48, 96 36 C 105 26, 108 16, 112 16 C 118 16, 124 38, 138 42 C 154 46, 168 34, 184 39 C 194 42, 200 46, 206 46"
                      stroke="url(#waveLineGrad)"
                      strokeWidth="2"
                      strokeLinecap="round"
                    />
                    <circle cx="112" cy="16" r="7" fill="rgba(96, 165, 250, 0.35)" />
                    <circle cx="112" cy="16" r="3" fill="#ffffff" />
                  </svg>
                </div>

                <div className={styles.spectrumChart}>
                  {SPECTRUM_COLUMNS.map((dots, colIdx) => (
                    <div key={colIdx} className={styles.spectrumCol}>
                      {Array.from({ length: dots }).map((_, dotIdx) => (
                        <span
                          key={dotIdx}
                          className={styles.spectrumDot}
                          style={{ opacity: 0.25 + (dotIdx / dots) * 0.65 }}
                        />
                      ))}
                    </div>
                  ))}
                </div>
              </div>

              {/* 实时预警文案 */}
              <div className={styles.reportText}>
                <div className={styles.reportLabel}>自动化 AI 实时报告：</div>
                <p className={styles.reportBody}>
                  【智能预警】检测到 A3 库区核心原料库存低于阈值，建议立即采购，已为您生成采购草稿
                </p>
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* 右侧亮色登录表单区 */}
      <main className={styles.formPanel}>
        <div className={styles.formContainer}>
          <div className={styles.heading}>
            <Title level={2} className={styles.title}>
              欢迎回来
            </Title>
            <Paragraph className={styles.subtitle}>登录 AI Native ERP 系统</Paragraph>
          </div>

          <Form<LoginFormValues>
            name="login"
            size="large"
            initialValues={{ remember: false }}
            onFinish={onFinish}
            autoComplete="off"
            requiredMark={false}
          >
            <Form.Item
              name="username"
              className={styles.fieldItem}
              rules={[{ required: true, message: '请输入用户名' }]}
            >
              <Input
                className={styles.input}
                prefix={<UserOutlined className={styles.inputIcon} />}
                placeholder="用户名"
                aria-label="用户名"
                autoComplete="username"
              />
            </Form.Item>

            <Form.Item
              name="password"
              className={styles.fieldItem}
              rules={[{ required: true, message: '请输入密码' }]}
            >
              <Input.Password
                className={styles.input}
                prefix={<LockOutlined className={styles.inputIcon} />}
                placeholder="密码"
                aria-label="密码"
                autoComplete="current-password"
              />
            </Form.Item>

            <div className={styles.formOptions}>
              <Form.Item name="remember" valuePropName="checked" noStyle>
                <Checkbox className={styles.rememberCheck}>7天内免登录</Checkbox>
              </Form.Item>
              <button
                type="button"
                className={styles.forgotLink}
                onClick={handleForgotPassword}
              >
                忘记密码?
              </button>
            </div>

            <Form.Item className={styles.submit}>
              <Button
                type="primary"
                htmlType="submit"
                loading={loading}
                block
                size="large"
                className={styles.submitBtn}
              >
                登录系统
              </Button>
            </Form.Item>
          </Form>

          <div className={styles.divider} role="separator">
            <span>其他登录方式</span>
          </div>

          <div className={styles.socialRow}>
            <button
              type="button"
              className={styles.socialBtn}
              onClick={() => handleThirdPartyLogin('飞书')}
            >
              <FeishuIcon />
              <span>飞书</span>
            </button>
            <button
              type="button"
              className={styles.socialBtn}
              onClick={() => handleThirdPartyLogin('钉钉')}
            >
              <DingTalkIcon />
              <span>钉钉</span>
            </button>
          </div>
        </div>
      </main>
    </div>
  );
}
