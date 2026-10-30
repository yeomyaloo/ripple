import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 개발: `npm run dev` (5173) → /api 는 ripple.jar dashboard(8787)로 프록시
// 빌드: ripple-core 리소스(web/)로 출력 → mvn package 시 jar 에 포함되어 java -jar 하나로 실행
export default defineConfig({
  plugins: [react()],
  base: '/',
  server: {
    port: 5173,
    proxy: { '/api': 'http://localhost:8787' },
  },
  build: {
    outDir: '../ripple-core/src/main/resources/web',
    emptyOutDir: true,
    chunkSizeWarningLimit: 800,
    // 고정 파일명 — 빌드할 때마다 이름이 바뀌어 옛 파일이 커밋에 쌓이지 않게 (서버가 no-store 로 내려 캐시 문제 없음)
    rollupOptions: {
      output: { entryFileNames: 'assets/index.js', chunkFileNames: 'assets/[name].js', assetFileNames: 'assets/[name][extname]' },
    },
  },
});
