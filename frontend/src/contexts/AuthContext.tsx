import { useEffect, useState, type ReactNode } from 'react'

import {
    ACCESS_TOKEN_KEY,
    getAccessToken,
    getRefreshToken,
    logout as clearSession,
    login as authenticate,
    revokeRemoteSession,
} from '../services/authService'

import { AuthContext } from './authContextDefinition'

export function AuthProvider({ children }: { children: ReactNode }) {
    const [isAuthenticated, setIsAuthenticated] = useState(
        () => Boolean(getAccessToken()),
    )

    useEffect(() => {
        function handleSessionExpired() {
            setIsAuthenticated(false)
        }

        // Login ou logout em outra aba: o evento storage só dispara nas demais abas.
        function handleStorage(event: StorageEvent) {
            if (event.key !== null && event.key !== ACCESS_TOKEN_KEY) {
                return
            }

            setIsAuthenticated(Boolean(getAccessToken()))
        }

        window.addEventListener('atlasone:logout', handleSessionExpired)
        window.addEventListener('storage', handleStorage)

        return () => {
            window.removeEventListener('atlasone:logout', handleSessionExpired)
            window.removeEventListener('storage', handleStorage)
        }
    }, [])

    async function signIn(credentials: Parameters<typeof authenticate>[0]) {
        await authenticate(credentials)
        setIsAuthenticated(true)
    }

    /**
     * Encerra a sessão local na hora e, em paralelo, pede a revogação no servidor.
     * Se a API estiver fora do ar, o usuário sai do mesmo jeito.
     */
    function signOut() {
        const refreshToken = getRefreshToken()

        clearSession()

        void revokeRemoteSession(refreshToken)
    }

    return (
        <AuthContext.Provider
            value={{
                isAuthenticated,
                signIn,
                signOut,
            }}
        >
            {children}
        </AuthContext.Provider>
    )
}