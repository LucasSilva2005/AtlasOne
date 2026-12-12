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
