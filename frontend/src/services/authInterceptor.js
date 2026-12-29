/**
 * Reports refused requests centrally, including ones whose caller swallows the error.
 * The error is still rejected so existing handling runs.
 */
export function installAuthInterceptor(api, onSignedOut) {
  api.interceptors.response.use(undefined, error => {
    const status = error.response?.status
    if (status === 401 || status === 403) onSignedOut()
    return Promise.reject(error)
  })
}
