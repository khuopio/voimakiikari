declare const __WEB_VERSION__: string;

/** The web app's version, set at build time (see vite.config.ts); `dev` outside a deploy. */
export const WEB_VERSION: string = typeof __WEB_VERSION__ === 'string' ? __WEB_VERSION__ : 'dev';
