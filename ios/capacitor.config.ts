import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.campus.assistant',
  appName: '湖师大文理助手',
  webDir: 'dist',
  ios: {
    contentInset: 'never',
    backgroundColor: '#F2F6FC',
    allowsLinkPreview: false,
    scrollEnabled: true,
  },
};

export default config;
