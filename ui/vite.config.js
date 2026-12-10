import { defineConfig } from 'vite';
export default defineConfig({ base:'./',build:{outDir:'dist',emptyOutDir:true,
  rollupOptions:{output:{entryFileNames:'assets/console-[hash].js',chunkFileNames:'assets/console-[hash].js',assetFileNames:'assets/console-[hash][extname]'}}}});
