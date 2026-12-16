// Erro de uma chamada à API, com o código HTTP para quem precisar tratar casos específicos (ex.: 403).
export class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

export async function readApiError(
  response: Response,
  fallback: string,
): Promise<ApiError> {
  try {
    const data = await response.json()

    if (data && typeof data.detail === 'string' && data.detail) {
      return new ApiError(data.detail, response.status)
    }
  } catch {
    // Resposta sem corpo JSON.
  }

  return new ApiError(fallback, response.status)
}
