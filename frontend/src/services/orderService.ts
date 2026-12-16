import { apiRequest } from './apiClient'
import { readApiError } from './apiError'

export interface OrderItemPayload {
  id: string | null
  sku: string | null
  productName: string
  description: string | null
  quantity: number
  unit: string | null
  unitPrice: number
  discount: number
  position: number
}

// Dados do cliente gravados pela API na mesma transação do pedido.
export interface OrderCustomerPayload {
  name: string
  document: string | null
  phone: string | null
  email: string | null
}

export interface OrderPayload {
  customerId: string | null
  customer: OrderCustomerPayload | null
  source: string
  orderNumber: string | null
  shippingCost: number
  discount: number
  recipientName: string | null
  recipientPhone: string | null
  recipientEmail: string | null
  /** CPF ou CNPJ do destinatário (snapshot do pedido); o backend normaliza e valida. */
  recipientDocument: string | null
  postalCode: string | null
  street: string | null
  addressNumber: string | null
  complement: string | null
  neighborhood: string | null
  city: string | null
  state: string | null
  /** País do endereço; ausente = BR. Reenviado na edição para não alterar o endereço. */
  countryCode?: string | null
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
  /** CPF ou CNPJ do destinatário (snapshot do pedido); o backend normaliza e valida. */
  recipientDocument: string | null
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
  /**
   * Há entrega vinculada que não foi cancelada (disponível, aceita, em rota, entregue ou com
   * falha). Nesse caso o backend só aceita alterar as observações do pedido.
   */
  hasActiveDeliveries: boolean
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

export interface ApiOrderEvent {
  id: string
  eventType: string
  title: string
  description: string | null
  occurredAt: string
  performedBy: { userId: string; name: string | null } | null
  statusFrom: string | null
  statusTo: string | null
  changes: Record<string, unknown>
}

export async function getOrder(id: string): Promise<ApiOrder> {
  const response = await apiRequest(`/orders/${id}`)

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível carregar o pedido.')
  }

  return response.json()
}

export async function listOrderEvents(id: string): Promise<ApiOrderEvent[]> {
  const response = await apiRequest(`/orders/${id}/events`)

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível carregar o histórico do pedido.')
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

export type OrderStatusCode = 'pending' | 'picking' | 'ready' | 'cancelled'

export async function updateOrderStatus(
  id: string,
  status: OrderStatusCode,
  reason?: string,
): Promise<ApiOrder> {
  const response = await apiRequest(`/orders/${id}/status`, {
    method: 'PATCH',
    body: JSON.stringify({ status, reason: reason ?? null }),
  })

  if (!response.ok) {
    throw await readApiError(response, 'Não foi possível alterar o status do pedido.')
  }

  return response.json()
}
