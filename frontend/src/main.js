import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import vuetify from './plugins/vuetify'
import api from './services/api'
import { installAuthInterceptor } from './services/authInterceptor'
import { useAuthStore } from './stores/auth'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
installAuthInterceptor(api, useAuthStore(pinia).markExpired)
app.use(router)
app.use(vuetify)

app.mount('#app')
