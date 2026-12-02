import { defineConfig } from 'vite';

export default defineConfig({
  root: './',
  build: {
    outDir: 'dist',
    assetsDir: 'website-assets',
    emptyOutDir: true,
    rollupOptions: {
      // 两个入口：品牌首页 `/`，网课卡密站 `/course`。
      // 网关只按这两个文档路径分流，新增入口必须同步改 platform-api 的 router.mjs。
      input: {
        main: 'index.html',
        course: 'course/index.html',
      },
    },
  },
  server: {
    port: 5188,
  },
});
