import { describe, expect, it } from 'vitest';
import { compareVersions, isNewerVersion, parseIosVersionFromAssets } from './update';

describe('parseIosVersionFromAssets', () => {
  it('从 Release 资产名解析 iOS 版本号', () => {
    const html = [
      '<a href="/YuXiaJianWen/campus-assistant/releases/download/v0.8.2/campus-assistant-v0.8.2.apk">campus-assistant-v0.8.2.apk</a>',
      '<a href="/YuXiaJianWen/campus-assistant/releases/download/v0.8.2/campus-assistant-ios-v0.8.8-unsigned.ipa">campus-assistant-ios-v0.8.8-unsigned.ipa</a>',
      '<a href="/YuXiaJianWen/campus-assistant/releases/download/v0.8.2/SHA256SUMS.txt">SHA256SUMS.txt</a>',
    ].join('\n');
    expect(parseIosVersionFromAssets(html)).toBe('0.8.8');
  });

  it('同时出现多个 iOS 包时取最高版本', () => {
    const text = 'campus-assistant-ios-v0.8.9-unsigned.ipa campus-assistant-ios-v0.8.10-unsigned.ipa';
    expect(parseIosVersionFromAssets(text)).toBe('0.8.10');
  });

  it('iOS 版号大于安卓 tag 也按 iOS 版号比较', () => {
    const html = 'campus-assistant-ios-v0.8.8-unsigned.ipa';
    const ios = parseIosVersionFromAssets(html)!;
    expect(isNewerVersion(ios, '0.8.7')).toBe(true);
    expect(isNewerVersion(ios, '0.8.8')).toBe(false);
  });

  it('没有 iOS 安装包时返回 null', () => {
    expect(parseIosVersionFromAssets('campus-assistant-v0.8.2.apk SHA256SUMS.txt')).toBeNull();
    expect(parseIosVersionFromAssets('')).toBeNull();
  });

  it('版本比较按数字逐段比较', () => {
    expect(compareVersions('0.8.10', '0.8.9')).toBe(1);
    expect(compareVersions('v0.8.8', '0.8.8')).toBe(0);
    expect(compareVersions('0.8.7', '0.8.8')).toBe(-1);
  });
});
