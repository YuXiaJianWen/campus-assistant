import { KeychainStore, UserStore } from '../data/storage';
import { EduRepository } from '../data/edu';
import { QzxyRepository } from '../data/qzxy';
import { ElectricityRepository } from '../data/electricity';

/** 应用级单例仓库：凭据进 Keychain，业务数据按用户隔离保存在本机。 */
export const keychain = new KeychainStore();
export const users = new UserStore();
export const eduRepo = new EduRepository(keychain, users);
export const qzxyRepo = new QzxyRepository(keychain, users);
export const elecRepo = new ElectricityRepository(keychain, users);

export const APP_VERSION: string = typeof __APP_VERSION__ !== 'undefined' ? __APP_VERSION__ : 'dev';
