import { ConfigProvider } from 'antd';
import { createElement, type ReactNode } from 'react';
import type { ThemeConfig } from 'antd';
import './ledger.less';
import { matchRouteTitle } from './layout/routeMeta';
import { readSession } from './session/storage';
import type { SessionState } from './session/types';

export type InitialState = {
  session: SessionState;
};

export async function getInitialState(): Promise<InitialState> {
  return { session: readSession() };
}

export function onRouteChange({ location }: { location: { pathname: string } }) {
  if (typeof document !== 'undefined') {
    const title = matchRouteTitle(location.pathname);
    document.title = title ? title + ' · AI Native ERP' : 'AI Native ERP';
  }
}

const ledgerTheme: ThemeConfig = {
  token: {
    colorPrimary: '#155bb9',
    colorPrimaryHover: '#114e9d',
    colorText: '#192233',
    colorTextSecondary: '#546174',
    colorBorder: '#8593a6',
    colorBorderSecondary: '#dce3ec',
    colorBgLayout: '#fff',
    colorFillAlter: '#f2f5f9',
    colorError: '#a33030',
    colorWarning: '#805019',
    borderRadius: 6,
    fontFamily: 'var(--erp-font)',
    lineHeight: 1.55,
  },
  components: {
    Menu: {
      itemSelectedBg: '#155bb9',
      itemSelectedColor: '#fff',
      itemHoverBg: '#eaf2ff',
      itemHoverColor: '#114e9d',
      itemHeight: 46,
    },
    Table: { headerBg: '#f2f5f9', cellPaddingBlock: 9, borderColor: '#dce3ec' },
  },
};

export function rootContainer(container: ReactNode) {
  return createElement(ConfigProvider, { theme: ledgerTheme }, container);
}
