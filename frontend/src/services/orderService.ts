import { apiRequest } from './apiClient'
import { readApiError } from './apiError'

export interface OrderItemPayload {
  sku: string | null
  productName: string
  description: string | null
  quantity: number
  unit: string | null
  unitPrice: number
  discount: number
  position: number
}

export interface OrderPayload {
  customerId: string
  source: string
  orderNumber: string | null
  shippingCost: number
  discount: number
  recipientName: string | null
  recipientPhone: string | null
  recipientEmail: string | null
  postalCode: string | null
  street: string | null
  addressNumber: string | null
  complement: string | null
  neighborhood: string | null
  city: string | null
  state: string | null
  notes: string | null
  items: OrderItemPayload[]
}

export interface ApiOrderItem {
  id: string
  sku: string | null
  productName: string
  description: string | null
  quantity: number
  unit: string | null
  unitPrice: number
  discount: number
  total: number
  position: number
}

export interface ApiOrder {
  id: string
  customerId: string
  source: string
  externalOrderId: string | null
  orderNumber: string | null
  status: string
  currency: string
  subtotal: number
  shippingCost: number
  discount: number
  total: number
  placedAt: string | null
  recipientName: string | null
  recipientPhone: string | null
  recipientEmail: string | null
  postalCode: string | null
  street: string | null
  addressNumber: string | null
  complement: string | null
  neighborhood: string | null
  city: string | null
  state: string | null
  countryCode: string
  notes: string | null
  items: ApiOrderItem[]
  createdAt: string
  updatedAt: string
}

export async function listOrders(): Promise<ApiOrder[]> {
  const response = await apiRequest('/orders')

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível carregar os pedidos.')
  }

  return response.json()
}

export async function createOrder(payload: OrderPayload): Promise<ApiOrder> {
  const response = await apiRequest('/orders', {
    method: 'POST',
    body: JSON.stringify(payload),
  })

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível cadastrar o pedido.')
  }

  return response.json()
}

export async function updateOrder(
  id: string,
  payload: OrderPayload,
): Promise<ApiOrder> {
  const response = await apiRequest(`/orders/${id}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível salvar o pedido.')
  }

  return response.json()
}
