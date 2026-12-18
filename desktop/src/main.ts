import {createApp} from 'vue'
import {createPinia} from 'pinia'
import App from './App.vue'
import router from './router'
import './styles/themes.css'
import {toast} from './api/tauri'
const app=createApp(App)
app.config.errorHandler=(error)=>toast(typeof error==='string'?error:'操作未完成，请检查输入或文件格式')
app.use(createPinia()).use(router).mount('#app')
