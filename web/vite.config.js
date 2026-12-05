import { defineConfig, loadEnv } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'NFCC_');
  const proxy = { '/api': env.NFCC_API_TARGET ?? 'http://127.0.0.1:8080' };

  return {
    plugins: [vue()],
    server: { proxy },
    preview: { proxy },
  };
});
