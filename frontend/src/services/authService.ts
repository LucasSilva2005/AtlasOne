import { API_BASE_URL } from './api'

export interface LoginRequest {
    organizationSlug: string
    email: string
    password: string
}

export interface AuthResponse {
    accessToken: string
    refreshToken: string
    tokenType: string
    expiresIn: number
}

export async function login(
    credentials: LoginRequest,
): Promise<AuthResponse> {
    const response = await fetch(`${API_BASE_URL}/auth/login`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(credentials),
    })

    if (!response.ok) {
        if (response.status === 401) {
            throw new Error('Empresa, e-mail ou senha inválidos.')
        }

        if (response.status === 429) {
            throw new Error(
                'Muitas tentativas de login. Aguarde alguns minutos e tente novamente.',
            )
        }

        throw new Error('Não foi possível realizar o login. Tente novamente.')
    }

    const data: AuthResponse = await response.json()

    storeTokens(data)

    return data
}

export const ACCESS_TOKEN_KEY = 'atlasone_access_token'
export const REFRESH_TOKEN_KEY = 'atlasone_refresh_token'

const REFRESH_LOCK_NAME = 'atlasone:refresh-token'
const REMOTE_LOGOUT_TIMEOUT_MS = 5000

function storeTokens(data: AuthResponse): void {
    localStorage.setItem(ACCESS_TOKEN_KEY, data.accessToken)
    localStorage.setItem(REFRESH_TOKEN_KEY, data.refreshToken)
}

/**
 * Limpa a sessão local. Outras abas são avisadas pelo evento `storage`,
 * que o AuthProvider escuta.
 */
export function logout(): void {
    localStorage.removeItem(ACCESS_TOKEN_KEY)
    localStorage.removeItem(REFRESH_TOKEN_KEY)

    window.dispatchEvent(new Event('atlasone:logout'))
}

/**
 * Pede ao servidor para revogar a sessão do refresh token. Nunca lança erro:
 * a saída local não depende do servidor estar disponível.
 */
export async function revokeRemoteSession(
    refreshToken: string | null,
): Promise<void> {
    if (!refreshToken) {
        return
    }

    const controller = new AbortController()
    const timeout = window.setTimeout(
        () => controller.abort(),
        REMOTE_LOGOUT_TIMEOUT_MS,
    )

    try {
        await fetch(`${API_BASE_URL}/auth/logout`, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
            },
            body: JSON.stringify({ refreshToken }),
            signal: controller.signal,
            keepalive: true,
        })
    } catch {
        // API indisponível: a sessão local já foi encerrada.
    } finally {
        window.clearTimeout(timeout)
    }
}

export function getAccessToken(): string | null {
    return localStorage.getItem(ACCESS_TOKEN_KEY)
}

export function getRefreshToken(): string | null {
    return localStorage.getItem(REFRESH_TOKEN_KEY)
}

/**
 * Renova o access token. Entre abas, um Web Lock garante que só uma renove
 * por vez: quem esperou o lock e encontra um access token diferente do que
 * falhou usa o token que a outra aba acabou de obter, em vez de reenviar um
 * refresh token já rotacionado (o que o servidor trataria como reuso).
 */
export async function refreshAccessToken(
    staleAccessToken: string | null = null,
): Promise<string> {
    const run = () => performRefresh(staleAccessToken)

    if (typeof navigator !== 'undefined' && navigator.locks) {
        return navigator.locks.request(REFRESH_LOCK_NAME, run)
    }

    return run()
}

async function performRefresh(
    staleAccessToken: string | null,
): Promise<string> {
    const currentAccessToken = getAccessToken()

    if (
        staleAccessToken &&
        currentAccessToken &&
        currentAccessToken !== staleAccessToken
    ) {
        return currentAccessToken
    }

    const refreshToken = getRefreshToken()

    if (!refreshToken) {
        logout()
        throw new Error('Sessão expirada. Faça login novamente.')
    }

    const response = await fetch(`${API_BASE_URL}/auth/refresh`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify({ refreshToken }),
    })

    if (!response.ok) {
        logout()
        throw new Error('Sessão expirada. Faça login novamente.')
    }

    const data: AuthResponse = await response.json()

    storeTokens(data)

    return data.accessToken
}