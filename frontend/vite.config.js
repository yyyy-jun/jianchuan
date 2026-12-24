import { readFileSync } from 'node:fs'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 构建时注入版本号（左下角版本标识）；发布客户端前与 desktop/package.json 同步递增
const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'))

// =====================================================================
// 简传前端 Vite 配置
// =====================================================================
// 关键配置：
// 1. dev server 把 /api 和 /ws 代理到后端 Spring Boot（8080），
//    这样前端开发时不用处理跨域，和生产环境路径一致。
// 2. WebSocket 代理需要 ws: true。
// 3. mode=desktop（npm run build:desktop）用于桌面客户端：
//    - base 改为相对路径 './'，否则 file:// 下资源会解析到磁盘根目录
//    - 产物输出到 dist-desktop，不影响 Web 端的 dist
//    - 后端地址由 .env.desktop 中的 VITE_API_BASE 固定
// =====================================================================

export default defineConfig(({ mode }) => {
  const isDesktop = mode === 'desktop'

  return {
    plugins: [vue()],

    base: isDesktop ? './' : '/',

    define: {
      __APP_VERSION__: JSON.stringify(pkg.version || '0.0.0')
    },

    server: {
      port: 5173,
      host: '0.0.0.0',          // 局域网内其他设备能访问
      open: true,                // 启动时自动打开浏览器

      // 开发代理 → 后端 Spring Boot
      proxy: {
        '/api': {
          target: 'http://localhost:8080',
          changeOrigin: true
        },
        '/ws': {
          target: 'ws://localhost:8080/api',  // 注意：后端 context-path=/api，WebSocket 实际路径是 /api/ws/chat
          ws: true,              // WebSocket 协议
          changeOrigin: true
        }
      }
    },

    build: {
      outDir: isDesktop ? 'dist-desktop' : 'dist',
      sourcemap: false
    }
  }
})
