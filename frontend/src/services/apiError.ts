export async function readApiError(
  response: Response,
  fallback: string,
): Promise<Error> {
  try {
    const data = await response.json()

    if (data && typeof data.detail === 'string' && data.detail) {
      return new Error(data.detail)
    }
  } catch {
    // Resposta sem corpo JSON.
  }

  return new Error(fallback)
}
