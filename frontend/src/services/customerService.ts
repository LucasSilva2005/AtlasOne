import { apiRequest } from './apiClient'
import { readApiError } from './apiError'

export interface Customer {
  id: string
  name: string
  document: string | null
  phone: string | null
  email: string | null
  status: string
  notes: string | null
}

export interface CustomerInput {
  name: string
  document: string | null
  phone: string | null
  email: string | null
}

/** Dados do cadastro devolvidos pela busca por documento (somente o necessário ao formulário). */
export interface CustomerLookup {
  id: string
  name: string
  document: string | null
  phone: string | null
  email: string | null
}

/**
 * Busca o cliente da organização pelo CPF/CNPJ (com ou sem máscara).
 * O documento vai no corpo (POST), nunca na URL, para não ficar em logs de acesso.
 * Retorna null quando não há cadastro (404); documento inválido gera ApiError 400.
 */
export async function findCustomerByDocument(
  document: string,
): Promise<CustomerLookup | null> {
  const response = await apiRequest('/customers/by-document', {
    method: 'POST',
    body: JSON.stringify({ document }),
  })

  if (response.status === 404) {
    return null
  }

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível consultar o documento.')
  }

  return response.json()
}

export async function listCustomers(): Promise<Customer[]> {
  const response = await apiRequest('/customers')

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível carregar os clientes.')
  }

  return response.json()
}

export async function createCustomer(input: CustomerInput): Promise<Customer> {
  const response = await apiRequest('/customers', {
    method: 'POST',
    body: JSON.stringify(input),
  })

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível cadastrar o cliente.')
  }

  return response.json()
}

export async function updateCustomer(
  id: string,
  input: CustomerInput,
): Promise<Customer> {
  const response = await apiRequest(`/customers/${id}`, {
    method: 'PUT',
    body: JSON.stringify(input),
  })

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível atualizar o cliente.')
  }

  return response.json()
}
