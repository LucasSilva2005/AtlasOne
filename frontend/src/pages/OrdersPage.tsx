import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import {
  CalendarDays,
  CheckCircle2,
  CircleHelp,
  ChevronLeft,
  ChevronRight,
  CircleDollarSign,
  Clock3,
  Package,
  Plus,
  Search,
  SlidersHorizontal,
  UserRound,
  X,
  XCircle,
} from 'lucide-react'

import './OrdersPage.css'

import {
  findCustomerByDocument,
  listCustomers,
  type Customer,
  type CustomerLookup,
} from '../services/customerService'
import { ApiError } from '../services/apiError'
import {
  createOrder,
  getOrder,
  listOrderEvents,
  listOrders,
  updateOrder,
  updateOrderStatus,
  type ApiOrder,
  type ApiOrderEvent,
  type OrderPayload,
  type OrderStatusCode,
} from '../services/orderService'

type OrderStatus =
  | 'Recebido'
  | 'Em separação'
  | 'Pronto para envio'
  | 'Cancelado'
  | 'Status desconhecido'

type Order = {
  id: string
  customerId: string
  source: string
  code: string
  customer: string
  /** Cadastro do cliente vinculado (pode diferir do destinatário gravado no pedido). */
  masterCustomer: { name: string; document: string | null } | null
  date: string
  total: number
  status: OrderStatus
  /** Entrega vinculada não cancelada: somente as observações podem ser editadas. */
  hasActiveDeliveries: boolean
  details?: OrderFormData | null
}

type OrderItem = {
  id?: string
  sku: string
  productName: string
  /** Descrição e unidade não aparecem no formulário, mas são reenviadas como vieram da API. */
  description: string | null
  unit: string | null
  quantity: string
  unitPrice: string
  discount: string
}

type EditableItemField = 'sku' | 'productName' | 'quantity' | 'unitPrice' | 'discount'

type OrderFormData = {
  customer: {
    name: string
    phone: string
    email: string
    document: string
  }
  address: {
    postalCode: string
    street: string
    number: string
    complement: string
    neighborhood: string
    city: string
    state: string
    countryCode: string
  }
  order: {
    orderNumber: string
    source: string
    shippingCost: string
    discount: string
    notes: string
  }
  items: OrderItem[]
}

type ViaCepResponse = {
  logradouro: string
  bairro: string
  localidade: string
  uf: string
  erro?: boolean
}

const createEmptyOrderForm = (): OrderFormData => ({
  customer: {
    name: '',
    phone: '',
    email: '',
    document: '',
  },
  address: {
    postalCode: '',
    street: '',
    number: '',
    complement: '',
    neighborhood: '',
    city: '',
    state: '',
    countryCode: 'BR',
  },
  order: {
    orderNumber: '',
    source: 'manual',
    shippingCost: '0',
    discount: '0',
    notes: '',
  },
  items: [
    {
      sku: '',
      productName: '',
      description: null,
      unit: null,
      quantity: '1',
      unitPrice: '',
      discount: '0',
    },
  ],
})



// Status gravados pela API -> rótulos exibidos na tela.
const statusLabels: Record<OrderStatusCode, OrderStatus> = {
  pending: 'Recebido',
  picking: 'Em separação',
  ready: 'Pronto para envio',
  cancelled: 'Cancelado',
}

const toStatusLabel = (status: string): OrderStatus =>
  statusLabels[status as OrderStatusCode] ?? 'Status desconhecido'

type StatusAction = {
  code: Exclude<OrderStatusCode, 'cancelled'>
  label: string
}

// Mesmas transições validadas pelo backend (OrderStatus.java).
// O cancelamento é tratado à parte porque exige motivo.
const statusActions: Record<OrderStatus, StatusAction[]> = {
  'Recebido': [{ code: 'picking', label: 'Iniciar separação' }],
  'Em separação': [
    { code: 'ready', label: 'Marcar como pronto para envio' },
    { code: 'pending', label: 'Voltar para Recebido' },
  ],
  'Pronto para envio': [{ code: 'picking', label: 'Voltar para separação' }],
  'Cancelado': [],
  'Status desconhecido': [],
}

const toLocalDateKey = (isoDate: string) => {
  const date = new Date(isoDate)
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')

  return `${date.getFullYear()}-${month}-${day}`
}

const toInputNumber = (value: number | null | undefined) =>
  value == null ? '' : String(value).replace('.', ',')

const blankToNull = (value: string) => {
  const trimmed = value.trim()
  return trimmed === '' ? null : trimmed
}

// O cadastro de clientes é restrito a administradores e operadores. Para outros perfis (403),
// a tela continua funcionando, apenas sem os dados do cadastro (ex.: CPF/CNPJ).
async function loadCustomersSafely(): Promise<Customer[]> {
  try {
    return await listCustomers()
  } catch (error) {
    if (error instanceof ApiError && error.status === 403) {
      return []
    }

    throw error
  }
}

async function fetchOrdersData() {
  const [apiOrders, apiCustomers] = await Promise.all([
    listOrders(),
    loadCustomersSafely(),
  ])

  const customersById = new Map(
    apiCustomers.map((customer) => [customer.id, customer]),
  )

  return {
    customers: apiCustomers,
    orders: apiOrders.map((order) =>
      toOrder(order, customersById.get(order.customerId)),
    ),
  }
}

function toOrder(apiOrder: ApiOrder, customer: Customer | undefined): Order {
  const customerName =
    apiOrder.recipientName || customer?.name || 'Cliente não informado'

  return {
    id: apiOrder.id,
    customerId: apiOrder.customerId,
    source: apiOrder.source,
    code: apiOrder.orderNumber || `PED-${apiOrder.id.slice(0, 8).toUpperCase()}`,
    customer: customerName,
    masterCustomer: customer
      ? { name: customer.name, document: customer.document }
      : null,
    date: toLocalDateKey(apiOrder.placedAt ?? apiOrder.createdAt),
    total: Number(apiOrder.total),
    status: toStatusLabel(apiOrder.status),
    hasActiveDeliveries: apiOrder.hasActiveDeliveries === true,
    details: {
      // Destinatário: somente o snapshot gravado no pedido, sem completar com o cadastro,
      // para que salvar o formulário não altere dados que o usuário não editou.
      customer: {
        name: apiOrder.recipientName ?? '',
        phone: apiOrder.recipientPhone ?? '',
        email: apiOrder.recipientEmail ?? '',
        document: apiOrder.recipientDocument ?? '',
      },
      address: {
        postalCode: apiOrder.postalCode ?? '',
        street: apiOrder.street ?? '',
        number: apiOrder.addressNumber ?? '',
        complement: apiOrder.complement ?? '',
        neighborhood: apiOrder.neighborhood ?? '',
        city: apiOrder.city ?? '',
        state: apiOrder.state ?? '',
        countryCode: apiOrder.countryCode ?? 'BR',
      },
      order: {
        orderNumber: apiOrder.orderNumber ?? '',
        source: apiOrder.source,
        shippingCost: toInputNumber(apiOrder.shippingCost),
        discount: toInputNumber(apiOrder.discount),
        notes: apiOrder.notes ?? '',
      },
      items: apiOrder.items.map((item) => ({
        id: item.id,
        sku: item.sku ?? '',
        productName: item.productName,
        description: item.description,
        unit: item.unit,
        quantity: String(item.quantity),
        unitPrice: toInputNumber(item.unitPrice),
        discount: toInputNumber(item.discount),
      })),
    },
  }
}

const filters = [
  'Todos',
  'Recebido',
  'Em separação',
  'Pronto para envio',
  'Cancelado',
] as const

type Filter = (typeof filters)[number]

const currency = (value: number) =>
  value.toLocaleString('pt-BR', {
    style: 'currency',
    currency: 'BRL',
  })

/** Número digitado (aceita vírgula decimal), ou null quando vazio ou inválido. */
const parseAmount = (value: string): number | null => {
  const trimmed = value.trim()

  if (trimmed === '') {
    return null
  }

  const parsed = Number(
    trimmed.includes(',') ? trimmed.replace(/\./g, '').replace(',', '.') : trimmed,
  )

  return Number.isFinite(parsed) ? parsed : null
}

/**
 * Produtos preenchidos: quantidade maior que zero e preço unitário informado, que pode ser 0
 * (brinde), mas não negativo. Retorna a mensagem do primeiro problema, ou null.
 */
function validateItems(items: OrderItem[]): string | null {
  const filled = items.filter((item) => item.productName.trim() !== '')

  if (filled.length === 0) {
    return 'Adicione pelo menos um produto.'
  }

  for (const item of filled) {
    const name = item.productName.trim()
    const quantity = parseAmount(item.quantity)
    const unitPrice = parseAmount(item.unitPrice)

    if (quantity === null || quantity <= 0) {
      return `A quantidade de "${name}" deve ser maior que zero.`
    }

    if (unitPrice === null) {
      return `Informe o preço unitário de "${name}" (pode ser 0).`
    }

    if (unitPrice < 0) {
      return `O preço unitário de "${name}" não pode ser negativo.`
    }
  }

  return null
}

const parseMoney = (value: string): number => {
  const normalized = value.trim().includes(',')
    ? value.trim().replace(/\./g, '').replace(',', '.')
    : value.trim()

  const parsed = Number(normalized)

  return Number.isFinite(parsed) ? parsed : 0
}

const formatDate = (value: string) =>
  new Date(`${value}T12:00:00`).toLocaleDateString('pt-BR')

const formatDateTime = (isoDate: string) =>
  new Date(isoDate).toLocaleString('pt-BR', {
    dateStyle: 'short',
    timeStyle: 'short',
  })

const historyFieldLabels: Record<string, string> = {
  order_number: 'Número do pedido',
  placed_at: 'Data do pedido',
  shipping_cost: 'Frete',
  discount: 'Desconto',
  // Eventos antigos, gravados antes de o histórico guardar só os nomes dos campos pessoais.
  recipient_name: 'Destinatário',
  recipient_phone: 'Telefone',
  recipient_email: 'E-mail',
  recipient_document: 'CPF/CNPJ do destinatário',
  postal_code: 'CEP',
  street: 'Rua',
  address_number: 'Número',
  complement: 'Complemento',
  neighborhood: 'Bairro',
  city: 'Cidade',
  state: 'UF',
  country_code: 'País',
  notes: 'Observações',
}

const historyValue = (value: unknown) =>
  value === null || value === undefined || value === '' ? '—' : String(value)

// Converte o metadata.changes de um evento em linhas legíveis.
const customerFieldLabels: Record<string, string> = {
  name: 'nome',
  document: 'CPF/CNPJ',
  phone: 'telefone',
  email: 'e-mail',
  address: 'endereço',
}

const fieldNames = (value: unknown) =>
  Array.isArray(value)
    ? value.map((name) => customerFieldLabels[String(name)] ?? String(name)).join(', ')
    : ''

function describeChanges(changes: Record<string, unknown> | null | undefined): string[] {
  if (!changes || typeof changes !== 'object') {
    return []
  }

  return Object.entries(changes).map(([field, value]) => {
    const change = (value ?? {}) as Record<string, unknown>

    // Dados pessoais do destinatário: o histórico guarda só quais campos mudaram.
    if (field === 'recipient') {
      return `Dados do destinatário alterados: ${fieldNames(change.fields) || '—'}`
    }

    // Eventos antigos, de quando a edição do pedido também alterava o cadastro do cliente.
    if (field === 'customer') {
      if (change.created === true) {
        return 'Cliente cadastrado junto com o pedido'
      }

      // Criação de pedido vinculada a um cliente que já existia (o cadastro não muda).
      if (change.created === false) {
        return 'Pedido vinculado a um cliente já cadastrado'
      }

      return `Cadastro do cliente atualizado: ${fieldNames(change.fields) || '—'}`
    }

    if (field === 'items') {
      return `Produtos: ${historyValue(change.added)} incluído(s), ${historyValue(change.updated)} alterado(s), ${historyValue(change.removed)} removido(s)`
    }

    if (field === 'customer_id') {
      return 'Cliente do pedido alterado'
    }

    const label = historyFieldLabels[field] ?? field

    // Dados pessoais de eventos antigos: a API informa só que houve alteração, sem valores.
    if (change.changed === true && !('from' in change) && !('to' in change)) {
      return `${label}: alterado`
    }

    return `${label}: ${historyValue(change.from)} → ${historyValue(change.to)}`
  })
}

function StatusBadge({ status }: { status: OrderStatus }) {
  const icons = {
    'Recebido': Clock3,
    'Em separação': Package,
    'Pronto para envio': CheckCircle2,
    'Cancelado': XCircle,
    'Status desconhecido': CircleHelp,
  }

  const Icon = icons[status]

  return (
    <span className={`order-status status-${status.toLowerCase().replaceAll(' ', '-').replace('ç', 'c').replace('ã', 'a')}`}>
      <Icon size={14} />
      {status}
    </span>
  )
}

export default function OrdersPage() {
  const [cepLoading, setCepLoading] = useState(false)
  const [cepMessage, setCepMessage] = useState('')
  const [orders, setOrders] = useState<Order[]>([])
  const [customers, setCustomers] = useState<Customer[]>([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [saving, setSaving] = useState(false)
  const [formError, setFormError] = useState('')
  // Cliente já cadastrado encontrado pelo documento digitado (somente na criação).
  const [matchedCustomer, setMatchedCustomer] = useState<CustomerLookup | null>(null)
  const [documentMessage, setDocumentMessage] = useState('')
  // Controle das consultas por documento: cada consulta recebe um número de sequência.
  // Só a consulta mais recente, e somente se o documento no campo ainda for o consultado,
  // pode alterar o formulário. Trocar, limpar o documento ou fechar o formulário invalida
  // as consultas em andamento.
  const documentLookupRef = useRef({ sequence: 0, document: '' })
  const [statusSaving, setStatusSaving] = useState(false)
  const [statusError, setStatusError] = useState('')
  const [cancelMode, setCancelMode] = useState(false)
  const [cancelReason, setCancelReason] = useState('')
  const [events, setEvents] = useState<ApiOrderEvent[]>([])
  const [eventsLoading, setEventsLoading] = useState(false)
  const [eventsError, setEventsError] = useState('')
  const [search, setSearch] = useState('')
  const [activeFilter, setActiveFilter] = useState<Filter>('Todos')
  const [currentPage, setCurrentPage] = useState(1)
  const [modalOpen, setModalOpen] = useState(false)
  const [selectedOrder, setSelectedOrder] = useState<Order | null>(null)
  const [editingOrder, setEditingOrder] = useState(false)
  const [orderForm, setOrderForm] = useState<OrderFormData>(
    createEmptyOrderForm,
  )

  const loadOrders = useCallback(() => {
    let cancelled = false

    fetchOrdersData()
      .then((data) => {
        if (cancelled) return

        setLoadError('')
        setCustomers(data.customers)
        setOrders(data.orders)
      })
      .catch((error: unknown) => {
        if (cancelled) return

        setLoadError(
          error instanceof Error
            ? error.message
            : 'Não foi possível carregar os pedidos.',
        )
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })

    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => loadOrders(), [loadOrders])

  function handleItemChange(
    index: number,
    field: EditableItemField,
    value: string,
  ) {
    setOrderForm((previous) => ({
      ...previous,
      items: previous.items.map((item, itemIndex) =>
        itemIndex === index
          ? { ...item, [field]: value }
          : item,
      ),
    }))
  }

  function handleAddItem() {
    setOrderForm((previous) => ({
      ...previous,
      items: [
        ...previous.items,
        {
          sku: '',
          productName: '',
          description: null,
          unit: null,
          quantity: '1',
          unitPrice: '',
          discount: '0',
        },
      ],
    }))
  }

  function handleRemoveItem(index: number) {
    setOrderForm((previous) => ({
      ...previous,
      items: previous.items.filter(
        (_, itemIndex) => itemIndex !== index,
      ),
    }))
  }



  function handlePostalCodeChange(value: string) {
    const digits = value.replace(/\D/g, '').slice(0, 8)

    const formatted =
      digits.length > 5
        ? `${digits.slice(0, 5)}-${digits.slice(5)}`
        : digits

    setOrderForm((previous) => ({
      ...previous,
      address: {
        ...previous.address,
        postalCode: formatted,
      },
    }))

    setCepMessage('')
  }

  const subtotal = orderForm.items.reduce((sum, item) => {
    const quantity = Math.max(0, parseMoney(item.quantity))
    const unitPrice = Math.max(0, parseMoney(item.unitPrice))
    const discount = Math.max(0, parseMoney(item.discount))

    const itemTotal = Math.max(
      0,
      quantity * unitPrice - discount,
    )

    return sum + itemTotal
  }, 0)

  const shippingCost = Math.max(
    0,
    parseMoney(orderForm.order.shippingCost),
  )

  const orderDiscount = Math.max(
    0,
    parseMoney(orderForm.order.discount),
  )

  const orderTotal = Math.max(
    0,
    subtotal + shippingCost - orderDiscount,
  )

  async function handlePostalCodeBlur() {
    const postalCode = orderForm.address.postalCode.replace(/\D/g, '')

    if (!postalCode) {
      setCepMessage('')
      return
    }

    if (postalCode.length !== 8) {
      setCepMessage('Digite um CEP válido com 8 números.')
      return
    }

    setCepLoading(true)
    setCepMessage('Consultando CEP...')

    try {
      const response = await fetch(
        `https://viacep.com.br/ws/${postalCode}/json/`,
      )

      if (!response.ok) {
        throw new Error('Falha na consulta')
      }

      const data: ViaCepResponse = await response.json()

      if (data.erro) {
        setCepMessage('CEP não encontrado. Confira os números.')
        return
      }

      setOrderForm((previous) => {
        // Não aplica o resultado se o CEP já tiver sido alterado.
        if (previous.address.postalCode.replace(/\D/g, '') !== postalCode) {
          return previous
        }

        return {
          ...previous,
          address: {
            ...previous.address,
            street: data.logradouro || previous.address.street,
            neighborhood: data.bairro || previous.address.neighborhood,
            city: data.localidade || previous.address.city,
            state: data.uf || previous.address.state,
          },
        }
      })

      setCepMessage('Endereço encontrado com sucesso!')
    } catch {
      setCepMessage('Não foi possível consultar o CEP. Tente novamente.')
    } finally {
      setCepLoading(false)
    }
  }

  const pageSize = 5

  const filteredOrders = useMemo(() => {
    const term = search.trim().toLowerCase()

    return orders.filter((order) => {
      const matchesSearch =
        order.code.toLowerCase().includes(term) ||
        order.customer.toLowerCase().includes(term)

      const matchesStatus =
        activeFilter === 'Todos' || order.status === activeFilter

      return matchesSearch && matchesStatus
    })
  }, [orders, search, activeFilter])

  const totalPages = Math.max(1, Math.ceil(filteredOrders.length / pageSize))

  const visibleOrders = filteredOrders.slice(
    (currentPage - 1) * pageSize,
    currentPage * pageSize,
  )

  const totalValue = orders.reduce((sum, order) => sum + order.total, 0)
  const readyCount = orders.filter((order) => order.status === 'Pronto para envio').length
  const processingCount = orders.filter((order) => order.status === 'Em separação').length

  function handleFilterChange(filter: Filter) {
    setActiveFilter(filter)
    setCurrentPage(1)
  }

  function handleSearchChange(value: string) {
    setSearch(value)
    setCurrentPage(1)
  }

  function handleEditOrder(order: Order) {
    if (!order.details) {
      return
    }

    setOrderForm({
      customer: { ...order.details.customer },
      address: { ...order.details.address },
      order: { ...order.details.order },
      items: order.details.items.map((item) => ({ ...item })),
    })

    setSelectedOrder(order)
    setEditingOrder(true)
    setFormError('')
    invalidateDocumentLookup('')
    setCepMessage('')
    setCepLoading(false)
    setModalOpen(true)
  }

  function resetStatusControls() {
    setStatusError('')
    setCancelMode(false)
    setCancelReason('')
  }

  async function loadEvents(orderId: string) {
    setEventsLoading(true)
    setEventsError('')

    try {
      setEvents(await listOrderEvents(orderId))
    } catch (error) {
      setEvents([])
      setEventsError(
        error instanceof Error
          ? error.message
          : 'Não foi possível carregar o histórico do pedido.',
      )
    } finally {
      setEventsLoading(false)
    }
  }

  function replaceOrder(apiOrder: ApiOrder) {
    const customer = customers.find(
      (current) => current.id === apiOrder.customerId,
    )
    const order = toOrder(apiOrder, customer)

    setOrders((previous) =>
      previous.map((current) => (current.id === order.id ? order : current)),
    )
    setSelectedOrder((current) => (current?.id === order.id ? order : current))

    return order
  }

  // Após uma falha, busca o estado real do pedido: outro usuário pode ter alterado o status.
  async function refreshOrder(orderId: string) {
    try {
      replaceOrder(await getOrder(orderId))
    } catch {
      // Mantém a mensagem de erro original; a lista pode ser recarregada pela página.
    }

    void loadEvents(orderId)
  }

  function openOrderDetails(order: Order) {
    resetStatusControls()
    setEvents([])
    setSelectedOrder(order)
    setEditingOrder(false)
    void loadEvents(order.id)
  }

  function closeOrderDetails() {
    if (statusSaving) {
      return
    }

    resetStatusControls()
    setSelectedOrder(null)
  }

  async function handleChangeStatus(status: OrderStatusCode, reason?: string) {
    if (!selectedOrder || statusSaving) {
      return
    }

    if (status === 'cancelled' && !reason?.trim()) {
      setStatusError('Informe o motivo do cancelamento.')
      return
    }

    setStatusSaving(true)
    setStatusError('')

    try {
      const savedOrder = await updateOrderStatus(
        selectedOrder.id,
        status,
        reason?.trim(),
      )

      replaceOrder(savedOrder)
      setCancelMode(false)
      setCancelReason('')
      void loadEvents(savedOrder.id)
    } catch (error) {
      setStatusError(
        error instanceof Error
          ? error.message
          : 'Não foi possível alterar o status do pedido.',
      )
      setCancelMode(false)
      await refreshOrder(selectedOrder.id)
    } finally {
      setStatusSaving(false)
    }
  }

  function openCreateModal() {
    setOrderForm(createEmptyOrderForm())
    setSelectedOrder(null)
    setEditingOrder(false)
    setFormError('')
    invalidateDocumentLookup('')
    setCepMessage('')
    setCepLoading(false)
    setModalOpen(true)
  }

  function closeFormModal() {
    if (saving) {
      return
    }

    setModalOpen(false)
    setEditingOrder(false)
    setFormError('')
    invalidateDocumentLookup('')
  }

  // Entrega vinculada não cancelada: somente as observações podem ser editadas
  // (mesmo que algum produto ainda não tenha sido distribuído).
  const activeDeliveriesLock =
    editingOrder && selectedOrder !== null && selectedOrder.hasActiveDeliveries

  // Edição restrita: produtos, valores e cliente bloqueados.
  const restrictedEdit =
    editingOrder &&
    selectedOrder !== null &&
    (selectedOrder.status !== 'Recebido' ||
      selectedOrder.source !== 'manual' ||
      selectedOrder.hasActiveDeliveries)

  // Pedido importado ou com entrega ativa: destinatário e endereço não podem ser alterados.
  const recipientLocked =
    editingOrder &&
    selectedOrder !== null &&
    (selectedOrder.source !== 'manual' || selectedOrder.hasActiveDeliveries)

  // Em separação ou pronto para envio: nome e CPF/CNPJ do destinatário ficam bloqueados;
  // telefone, e-mail, endereço e observações continuam editáveis.
  const recipientIdentityLocked =
    recipientLocked ||
    (editingOrder && selectedOrder !== null && selectedOrder.status !== 'Recebido')

  const activeDeliveriesMessage =
    'Este pedido possui entregas vinculadas que não foram canceladas. Apenas as observações podem ser editadas.'

  // Ao sair do campo de documento (criação): procura o cliente já cadastrado.
  // O cadastro encontrado não é alterado; ele só completa os campos vazios do destinatário.
  function invalidateDocumentLookup(currentDocument: string) {
    documentLookupRef.current = {
      sequence: documentLookupRef.current.sequence + 1,
      document: currentDocument.trim(),
    }
    setMatchedCustomer(null)
    setDocumentMessage('')
  }

  async function handleDocumentBlur() {
    if (editingOrder) {
      return
    }

    const document = orderForm.customer.document.trim()
    const sequence = documentLookupRef.current.sequence + 1

    documentLookupRef.current = { sequence, document }

    if (!document) {
      setMatchedCustomer(null)
      setDocumentMessage('')
      return
    }

    // Verdadeiro somente se nenhuma consulta mais nova começou e o campo não mudou.
    const isCurrentLookup = () =>
      documentLookupRef.current.sequence === sequence &&
      documentLookupRef.current.document === document

    try {
      const found = await findCustomerByDocument(document)

      if (!isCurrentLookup()) {
        return
      }

      setMatchedCustomer(found)

      if (!found) {
        setDocumentMessage('Nenhum cliente com este documento. Um novo cadastro será criado com os dados abaixo.')
        return
      }

      setDocumentMessage('')
      setOrderForm((previous) =>
        previous.customer.document.trim() !== document
          ? previous
          : {
              ...previous,
              customer: {
                ...previous.customer,
                name: previous.customer.name || found.name,
                phone: previous.customer.phone || (found.phone ?? ''),
                email: previous.customer.email || (found.email ?? ''),
              },
            },
      )
    } catch (error) {
      if (!isCurrentLookup()) {
        return
      }

      setMatchedCustomer(null)
      setDocumentMessage(
        error instanceof ApiError && error.status === 403
          ? ''
          : error instanceof Error
            ? error.message
            : 'Não foi possível consultar o documento.',
      )
    }
  }

  // Criação: cliente encontrado é vinculado por id; senão, o bloco "customer" cadastra um
  // cliente novo na mesma transação do pedido. Edição: o vínculo é mantido e o cadastro do
  // cliente nunca é enviado; o formulário altera apenas os dados do destinatário no pedido.
  function buildOrderPayload(): OrderPayload {
    const isEditing = editingOrder && selectedOrder !== null

    const customerId = isEditing
      ? selectedOrder.customerId
      : matchedCustomer?.id ?? null

    return {
      customerId,
      customer: customerId
        ? null
        : {
            name: orderForm.customer.name.trim(),
            // Enviado como digitado: a API normaliza e valida CPF/CNPJ (inclusive alfanumérico).
            document: blankToNull(orderForm.customer.document),
            phone: blankToNull(orderForm.customer.phone),
            email: blankToNull(orderForm.customer.email),
          },
      source: orderForm.order.source || 'manual',
      orderNumber: blankToNull(orderForm.order.orderNumber),
      shippingCost: Math.max(0, parseMoney(orderForm.order.shippingCost)),
      discount: Math.max(0, parseMoney(orderForm.order.discount)),
      recipientName: blankToNull(orderForm.customer.name),
      recipientPhone: blankToNull(orderForm.customer.phone),
      recipientEmail: blankToNull(orderForm.customer.email),
      recipientDocument: blankToNull(orderForm.customer.document),
      postalCode: blankToNull(orderForm.address.postalCode),
      street: blankToNull(orderForm.address.street),
      addressNumber: blankToNull(orderForm.address.number),
      complement: blankToNull(orderForm.address.complement),
      neighborhood: blankToNull(orderForm.address.neighborhood),
      city: blankToNull(orderForm.address.city),
      state: blankToNull(orderForm.address.state),
      countryCode: blankToNull(orderForm.address.countryCode),
      notes: blankToNull(orderForm.order.notes),
      items: orderForm.items
        .filter((item) => item.productName.trim() !== '')
        .map((item, index) => ({
          id: item.id ?? null,
          sku: blankToNull(item.sku),
          productName: item.productName.trim(),
          // Reenvia os valores originais: trocar por null contaria como alteração do produto.
          description: item.description ?? null,
          quantity: parseMoney(item.quantity),
          unit: item.unit ?? null,
          unitPrice: Math.max(0, parseMoney(item.unitPrice)),
          discount: Math.max(0, parseMoney(item.discount)),
          position: index + 1,
        })),
    }
  }

  async function handleSubmitOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()

    if (saving) {
      return
    }

    const customerName = orderForm.customer.name.trim()

    if (!customerName && !recipientLocked) {
      setFormError('Informe o nome do destinatário.')
      return
    }

    const itemError = validateItems(orderForm.items)

    if (itemError) {
      setFormError(itemError)
      return
    }

    const isEditing = editingOrder && selectedOrder !== null

    setSaving(true)
    setFormError('')

    try {
      const payload = buildOrderPayload()

      const savedOrder = isEditing
        ? await updateOrder(selectedOrder.id, payload)
        : await createOrder(payload)

      // Um cliente novo pode ter sido cadastrado junto com o pedido.
      // O pedido já foi salvo: uma falha aqui não deve aparecer como erro do pedido.
      const updatedCustomers = await loadCustomersSafely().catch(() => customers)
      setCustomers(updatedCustomers)

      const customer = updatedCustomers.find(
        (current) => current.id === savedOrder.customerId,
      )
      const order = toOrder(savedOrder, customer)

      setOrders((previous) =>
        isEditing
          ? previous.map((current) =>
              current.id === order.id ? order : current,
            )
          : [order, ...previous],
      )

      if (isEditing) {
        setSelectedOrder(order)
        void loadEvents(order.id)
      } else {
        setActiveFilter('Todos')
        setSearch('')
        setCurrentPage(1)
      }

      setOrderForm(createEmptyOrderForm())
      setEditingOrder(false)
      setCepMessage('')
      setCepLoading(false)
      setModalOpen(false)
    } catch (error) {
      setFormError(
        error instanceof Error
          ? error.message
          : 'Não foi possível salvar o pedido.',
      )

      if (isEditing) {
        await refreshOrder(selectedOrder.id)
      }
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="orders-page">
      <div className="orders-heading">
        <div>
          <div className="orders-eyebrow">GESTÃO OPERACIONAL</div>
          <h1>Pedidos</h1>
          <p>Gerencie os pedidos e acompanhe cada etapa da operação.</p>
        </div>

        <button className="new-order-button" onClick={openCreateModal}>
          <Plus size={18} />
          Novo pedido
        </button>
      </div>

      <section className="order-metrics">
        <article className="order-metric-card">
          <div className="metric-icon blue"><Package size={20} /></div>
          <div>
            <span>Total de pedidos</span>
            <strong>{orders.length}</strong>
            <small>Pedidos cadastrados</small>
          </div>
        </article>

        <article className="order-metric-card">
          <div className="metric-icon orange"><Clock3 size={20} /></div>
          <div>
            <span>Em separação</span>
            <strong>{processingCount}</strong>
            <small>Em preparação</small>
          </div>
        </article>

        <article className="order-metric-card">
          <div className="metric-icon green"><CheckCircle2 size={20} /></div>
          <div>
            <span>Prontos para envio</span>
            <strong>{readyCount}</strong>
            <small>Aguardando criação de entrega</small>
          </div>
        </article>

        <article className="order-metric-card">
          <div className="metric-icon purple"><CircleDollarSign size={20} /></div>
          <div>
            <span>Valor dos pedidos</span>
            <strong>{currency(totalValue)}</strong>
            <small>Volume cadastrado</small>
          </div>
        </article>
      </section>

      <section className="orders-panel">
        <div className="orders-panel-heading">
          <div>
            <h2>Todos os pedidos</h2>
            <p>Consulte, pesquise e filtre seus pedidos.</p>
          </div>

          <div className="orders-count">
            {filteredOrders.length} {filteredOrders.length === 1 ? 'pedido' : 'pedidos'}
          </div>
        </div>

        <div className="orders-toolbar">
          <div className="orders-search">
            <Search size={18} />
            <input
              type="text"
              placeholder="Buscar por código ou cliente..."
              value={search}
              onChange={(event) => handleSearchChange(event.target.value)}
            />
          </div>

          <div className="filter-label">
            <SlidersHorizontal size={16} />
            Filtrar por status
          </div>
        </div>

        <div className="order-filters">
          {filters.map((filter) => (
            <button
              key={filter}
              className={`order-filter ${activeFilter === filter ? 'active' : ''}`}
              onClick={() => handleFilterChange(filter)}
            >
              {filter}
            </button>
          ))}
        </div>

        <div className="orders-table-wrapper">
          <table className="orders-table">
            <thead>
              <tr>
                <th>Pedido</th>
                <th>Cliente</th>
                <th>Data</th>
                <th>Valor</th>
                <th>Status</th>
              </tr>
            </thead>

            <tbody>
              {visibleOrders.map((order) => (
                <tr
                  key={order.id}
                  className="order-row-clickable"
                  onClick={() => openOrderDetails(order)}
                >
                  <td>
                    <span className="order-code">{order.code}</span>
                  </td>
                  <td>
                    <div className="order-customer">
                      <div className="customer-avatar">
                        <UserRound size={16} />
                      </div>
                      <span>{order.customer}</span>
                    </div>
                  </td>
                  <td>
                    <span className="order-date">
                      <CalendarDays size={15} />
                      {formatDate(order.date)}
                    </span>
                  </td>
                  <td className="order-amount">{currency(order.total)}</td>
                  <td><StatusBadge status={order.status} /></td>
                </tr>
              ))}
            </tbody>
          </table>

          {loading && (
            <div className="orders-empty">
              <Clock3 size={30} />
              <strong>Carregando pedidos...</strong>
            </div>
          )}

          {!loading && loadError && (
            <div className="orders-empty">
              <XCircle size={30} />
              <strong>{loadError}</strong>
              <button
                type="button"
                className="cancel-order-button"
                onClick={() => {
                  setLoading(true)
                  setLoadError('')
                  loadOrders()
                }}
              >
                Tentar novamente
              </button>
            </div>
          )}

          {!loading && !loadError && visibleOrders.length === 0 && (
            <div className="orders-empty">
              <Package size={30} />
              <strong>Nenhum pedido encontrado</strong>
              <span>
                {orders.length === 0
                  ? 'Cadastre o primeiro pedido pelo botão "Novo pedido".'
                  : 'Tente alterar sua pesquisa ou os filtros.'}
              </span>
            </div>
          )}
        </div>

        <div className="orders-pagination">
          <span>
            Página {currentPage} de {totalPages}
          </span>

          <div className="pagination-actions">
            <button
              aria-label="Página anterior"
              disabled={currentPage === 1}
              onClick={() => setCurrentPage((page) => Math.max(1, page - 1))}
            >
              <ChevronLeft size={18} />
            </button>

            <button
              aria-label="Próxima página"
              disabled={currentPage >= totalPages}
              onClick={() => setCurrentPage((page) => Math.min(totalPages, page + 1))}
            >
              <ChevronRight size={18} />
            </button>
          </div>
        </div>
      </section>

      {modalOpen && (
        <div className="order-modal-backdrop" onClick={closeFormModal}>
          <section
            className="order-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="new-order-title"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="order-modal-heading">
              <div>
                <span>{editingOrder ? 'EDIÇÃO DE PEDIDO' : 'NOVO REGISTRO'}</span>
                <h2 id="new-order-title">
                  {editingOrder ? 'Editar pedido' : 'Cadastrar pedido'}
                </h2>
                <p>
                  {editingOrder
                    ? 'Altere as informações do pedido e salve as mudanças.'
                    : 'Informe os dados básicos do pedido.'}
                </p>
              </div>

              <button
                type="button"
                className="modal-close"
                aria-label="Fechar"
                onClick={closeFormModal}
              >
                <X size={20} />
              </button>
            </div>

            <form onSubmit={handleSubmitOrder}>
              {/* DADOS DO CLIENTE */}
              <section className="form-section">
                <h3 className="form-section-title">Destinatário</h3>

                {activeDeliveriesLock ? (
                  <p className="form-locked-note">{activeDeliveriesMessage}</p>
                ) : recipientLocked ? (
                  <p className="form-locked-note">
                    Pedido importado: destinatário e endereço são preservados como recebidos e não podem ser alterados.
                  </p>
                ) : recipientIdentityLocked ? (
                  <p className="form-locked-note">
                    Com o pedido em {selectedOrder?.status}, o nome e o CPF/CNPJ do destinatário não podem ser alterados. Corrija apenas telefone, e-mail, endereço e observações.
                  </p>
                ) : editingOrder ? (
                  <p className="form-hint">
                    Estes dados valem só para este pedido. O cadastro do cliente não é alterado.
                  </p>
                ) : null}

                <fieldset className="form-lock" disabled={recipientLocked}>
                <div className="form-grid">
                  <div className="form-field form-field-full">
                    <label htmlFor="order-customer">Nome completo</label>
                    <input
                      id="order-customer"
                      value={orderForm.customer.name}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          customer: {
                            ...previous.customer,
                            name: event.target.value,
                          },
                        }))
                      }
                      placeholder="Ex.: Maria Oliveira"
                      required={!recipientLocked}
                      disabled={recipientIdentityLocked}
                    />
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-phone">Telefone / WhatsApp</label>
                    <input
                      id="order-phone"
                      type="tel"
                      value={orderForm.customer.phone}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          customer: {
                            ...previous.customer,
                            phone: event.target.value,
                          },
                        }))
                      }
                      placeholder="(11) 99999-9999"
                    />
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-document">CPF / CNPJ</label>
                    <input
                      id="order-document"
                      value={orderForm.customer.document}
                      onChange={(event) => {
                        invalidateDocumentLookup(event.target.value)
                        setOrderForm((previous) => ({
                          ...previous,
                          customer: {
                            ...previous.customer,
                            document: event.target.value,
                          },
                        }))
                      }}
                      onBlur={() => void handleDocumentBlur()}
                      placeholder="CPF ou CNPJ (com ou sem máscara)"
                      disabled={recipientIdentityLocked}
                    />

                    {documentMessage && (
                      <small className="document-feedback">{documentMessage}</small>
                    )}
                  </div>

                  {matchedCustomer && (
                    <div className="form-field form-field-full">
                      <div className="matched-customer" role="status">
                        <strong>Cliente já cadastrado: {matchedCustomer.name}</strong>
                        <span>
                          O pedido será vinculado a este cadastro, sem alterá-lo. Os dados abaixo valem só para este pedido.
                        </span>
                      </div>
                    </div>
                  )}

                  <div className="form-field form-field-full">
                    <label htmlFor="order-email">E-mail</label>
                    <input
                      id="order-email"
                      type="email"
                      value={orderForm.customer.email}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          customer: {
                            ...previous.customer,
                            email: event.target.value,
                          },
                        }))
                      }
                      placeholder="cliente@email.com"
                    />
                  </div>
                </div>
                </fieldset>
              </section>

              {/* ENDEREÇO DE ENTREGA */}
              <section className="form-section">
                <h3 className="form-section-title">Endereço de entrega</h3>

                <fieldset className="form-lock" disabled={recipientLocked}>
                <div className="form-grid">
                  <div className="form-field">
                    <label htmlFor="order-postal-code">CEP</label>
                    <input
                      id="order-postal-code"
                      value={orderForm.address.postalCode}
                      onChange={(event) =>
                        handlePostalCodeChange(event.target.value)
                      }
                      onBlur={handlePostalCodeBlur}
                      placeholder="00000-000"
                      maxLength={9}
                    />

                    {cepMessage && (
                      <small
                        className={`cep-feedback ${cepMessage.includes('sucesso')
                          ? 'cep-success'
                          : cepMessage.includes('Consultando')
                            ? 'cep-loading'
                            : 'cep-error'
                          }`}
                      >
                        {cepLoading && '⏳ '}
                        {cepMessage}
                      </small>
                    )}
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-state">Estado (UF)</label>
                    <input
                      id="order-state"
                      value={orderForm.address.state}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          address: {
                            ...previous.address,
                            state: event.target.value.toUpperCase(),
                          },
                        }))
                      }
                      placeholder="Ex.: SP"
                      maxLength={2}
                    />
                  </div>

                  <div className="form-field form-field-full">
                    <label htmlFor="order-street">Rua / Avenida</label>
                    <input
                      id="order-street"
                      value={orderForm.address.street}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          address: {
                            ...previous.address,
                            street: event.target.value,
                          },
                        }))
                      }
                      placeholder="Nome da rua ou avenida"
                    />
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-number">Número</label>
                    <input
                      id="order-number"
                      value={orderForm.address.number}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          address: {
                            ...previous.address,
                            number: event.target.value,
                          },
                        }))
                      }
                      placeholder="Número"
                    />
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-complement">Complemento</label>
                    <input
                      id="order-complement"
                      value={orderForm.address.complement}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          address: {
                            ...previous.address,
                            complement: event.target.value,
                          },
                        }))
                      }
                      placeholder="Apto, bloco, sala..."
                    />
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-neighborhood">Bairro</label>
                    <input
                      id="order-neighborhood"
                      value={orderForm.address.neighborhood}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          address: {
                            ...previous.address,
                            neighborhood: event.target.value,
                          },
                        }))
                      }
                      placeholder="Bairro"
                    />
                  </div>

                  <div className="form-field">
                    <label htmlFor="order-city">Cidade</label>
                    <input
                      id="order-city"
                      value={orderForm.address.city}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          address: {
                            ...previous.address,
                            city: event.target.value,
                          },
                        }))
                      }
                      placeholder="Cidade"
                    />
                  </div>
                </div>
                </fieldset>
              </section>

              {/* PRODUTOS DO PEDIDO */}
              <section className="form-section">
                <h3 className="form-section-title">Produtos do pedido</h3>

                {restrictedEdit && (
                  <p className="form-locked-note">
                    {activeDeliveriesLock
                      ? activeDeliveriesMessage
                      : selectedOrder?.source !== 'manual'
                      ? 'Pedido importado: produtos, valores e cliente seguem o documento de origem e não podem ser alterados. Apenas as observações podem ser editadas.'
                      : `Com o pedido em ${selectedOrder?.status}, produtos, quantidades, valores e cliente não podem ser alterados. Corrija apenas telefone, e-mail, endereço e observações.`}
                  </p>
                )}

                <fieldset className="form-lock" disabled={restrictedEdit}>

                {orderForm.items.map((item, index) => {
                  const itemTotal = Math.max(
                    0,
                    parseMoney(item.quantity) * parseMoney(item.unitPrice) -
                    parseMoney(item.discount),
                  )

                  return (
                    <div className="form-section" key={index}>
                      <div className="form-section-title">
                        Produto {index + 1}
                      </div>

                      <div className="form-grid">
                        <div className="form-field">
                          <label>SKU</label>
                          <input
                            value={item.sku}
                            onChange={(event) =>
                              handleItemChange(index, 'sku', event.target.value)
                            }
                            placeholder="Código do produto"
                          />
                        </div>

                        <div className="form-field">
                          <label>Nome do produto</label>
                          <input
                            value={item.productName}
                            onChange={(event) =>
                              handleItemChange(index, 'productName', event.target.value)
                            }
                            placeholder="Nome do produto"
                          />
                        </div>

                        <div className="form-field">
                          <label>Quantidade</label>
                          <input
                            type="number"
                            min="0.01"
                            step="0.01"
                            value={item.quantity}
                            onChange={(event) =>
                              handleItemChange(index, 'quantity', event.target.value)
                            }
                          />
                        </div>

                        <div className="form-field">
                          <label>Preço unitário (R$)</label>
                          <input
                            value={item.unitPrice}
                            onChange={(event) =>
                              handleItemChange(index, 'unitPrice', event.target.value)
                            }
                            placeholder="Ex.: 150,00 (0 para brinde)"
                            inputMode="decimal"
                          />
                        </div>

                        <div className="form-field">
                          <label>Desconto do produto (R$)</label>
                          <input
                            value={item.discount}
                            onChange={(event) =>
                              handleItemChange(index, 'discount', event.target.value)
                            }
                            placeholder="Ex.: 10,00"
                            inputMode="decimal"
                          />
                        </div>
                      </div>

                      <p>Total do produto: <strong>{currency(itemTotal)}</strong></p>

                      <button
                        type="button"
                        className="cancel-order-button"
                        disabled={orderForm.items.length === 1}
                        onClick={() => handleRemoveItem(index)}
                      >
                        Remover produto
                      </button>
                    </div>
                  )
                })}

                <button
                  type="button"
                  className="new-order-button"
                  onClick={handleAddItem}
                >
                  <Plus size={16} />
                  Adicionar produto
                </button>
                </fieldset>
              </section>

              {/* VALORES DO PEDIDO */}
              <section className="form-section">
                <h3 className="form-section-title">Frete e descontos</h3>

                <fieldset className="form-lock" disabled={restrictedEdit}>
                <div className="form-grid">
                  <div className="form-field">
                    <label>Frete (R$)</label>
                    <input
                      value={orderForm.order.shippingCost}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          order: {
                            ...previous.order,
                            shippingCost: event.target.value,
                          },
                        }))
                      }
                      inputMode="decimal"
                    />
                  </div>

                  <div className="form-field">
                    <label>Desconto geral (R$)</label>
                    <input
                      value={orderForm.order.discount}
                      onChange={(event) =>
                        setOrderForm((previous) => ({
                          ...previous,
                          order: {
                            ...previous.order,
                            discount: event.target.value,
                          },
                        }))
                      }
                      inputMode="decimal"
                    />
                  </div>
                </div>
                </fieldset>

                <div className="order-total-summary">
                  <p>Subtotal dos produtos: <strong>{currency(subtotal)}</strong></p>
                  <p>Frete: <strong>{currency(shippingCost)}</strong></p>
                  <p>Desconto: <strong>- {currency(orderDiscount)}</strong></p>
                  <h3>Total do pedido: {currency(orderTotal)}</h3>
                </div>
              </section>

              {/* OBSERVAÇÕES */}
              <section className="form-section">
                <h3 className="form-section-title">Observações</h3>

                <div className="form-field form-field-full">
                  <label htmlFor="order-notes">Observações do pedido</label>
                  <textarea
                    id="order-notes"
                    className="form-textarea"
                    rows={3}
                    value={orderForm.order.notes}
                    onChange={(event) =>
                      setOrderForm((previous) => ({
                        ...previous,
                        order: {
                          ...previous.order,
                          notes: event.target.value,
                        },
                      }))
                    }
                    placeholder="Ex.: entregar no período da tarde"
                  />
                </div>
              </section>

              <div className="order-modal-note">
                <Clock3 size={16} />
                {editingOrder
                  ? 'As alterações ficam registradas no histórico do pedido. Pedidos com entregas vinculadas aceitam apenas mudanças nas observações.'
                  : 'O pedido será criado com o status Recebido. Nenhuma entrega será criada automaticamente.'}
              </div>

              {formError && (
                <div className="order-form-error" role="alert">
                  {formError}
                </div>
              )}

              <div className="order-modal-actions">
                <button
                  type="button"
                  className="cancel-order-button"
                  onClick={closeFormModal}
                  disabled={saving}
                >
                  Cancelar
                </button>

                <button
                  type="submit"
                  className="confirm-order-button"
                  disabled={saving}
                >
                  {saving
                    ? 'Salvando...'
                    : editingOrder
                      ? 'Salvar alterações'
                      : 'Cadastrar pedido'}
                </button>
              </div>
            </form>

          </section>
        </div>
      )}

      {selectedOrder && !modalOpen && (
        <div className="order-detail-backdrop">
          <section className="order-detail-modal">
            <div className="order-detail-header">
              <div>
                <span>DETALHES DO PEDIDO</span>
                <h2>{selectedOrder.code}</h2>
                <p>Confira todas as informações deste pedido.</p>
              </div>

              <button
                type="button"
                className="modal-close"
                aria-label="Fechar detalhes"
                onClick={closeOrderDetails}
              >
                <X size={20} />
              </button>
            </div>

            <div className="order-detail-content">
              <section className="detail-section">
                <h3>Informações gerais</h3>

                <div className="detail-grid">
                  <p><span>Pedido</span><strong>{selectedOrder.code}</strong></p>
                  <p><span>Data</span><strong>{formatDate(selectedOrder.date)}</strong></p>
                  <p><span>Cliente</span><strong>{selectedOrder.customer}</strong></p>
                  <p><span>Valor total</span><strong>{currency(selectedOrder.total)}</strong></p>
                  <p><span>Status</span><strong><StatusBadge status={selectedOrder.status} /></strong></p>
                </div>
              </section>

              <section className="detail-section">
                <h3>Andamento do pedido</h3>

                {selectedOrder.status === 'Cancelado' ? (
                  <p className="status-hint">
                    Este pedido foi cancelado e não pode mais ser alterado.
                  </p>
                ) : selectedOrder.status === 'Status desconhecido' ? (
                  <p className="status-hint">
                    O status gravado para este pedido não é reconhecido pelo sistema.
                    Alterações ficam bloqueadas até a correção do status.
                  </p>
                ) : cancelMode ? (
                  <div className="status-cancel-box">
                    <label htmlFor="cancel-reason">Motivo do cancelamento</label>
                    <textarea
                      id="cancel-reason"
                      value={cancelReason}
                      onChange={(event) => setCancelReason(event.target.value)}
                      placeholder="Ex.: cliente desistiu da compra"
                      rows={3}
                      disabled={statusSaving}
                      autoFocus
                    />

                    <div className="status-actions">
                      <button
                        type="button"
                        className="cancel-order-button"
                        disabled={statusSaving}
                        onClick={() => {
                          setCancelMode(false)
                          setCancelReason('')
                          setStatusError('')
                        }}
                      >
                        Voltar
                      </button>

                      <button
                        type="button"
                        className="status-danger-button"
                        disabled={statusSaving || !cancelReason.trim()}
                        onClick={() => void handleChangeStatus('cancelled', cancelReason)}
                      >
                        {statusSaving ? 'Cancelando...' : 'Confirmar cancelamento'}
                      </button>
                    </div>
                  </div>
                ) : (
                  <div className="status-actions">
                    {statusActions[selectedOrder.status].map((action) => (
                      <button
                        key={action.code}
                        type="button"
                        className="status-action-button"
                        disabled={statusSaving}
                        onClick={() => void handleChangeStatus(action.code)}
                      >
                        {action.label}
                      </button>
                    ))}

                    <button
                      type="button"
                      className="status-danger-button"
                      disabled={statusSaving}
                      onClick={() => {
                        setCancelMode(true)
                        setStatusError('')
                      }}
                    >
                      Cancelar pedido
                    </button>
                  </div>
                )}

                {statusError && (
                  <div className="order-form-error" role="alert">
                    {statusError}
                  </div>
                )}
              </section>

              {selectedOrder.details ? (
                <>
                  <section className="detail-section">
                    <h3>Destinatário do pedido</h3>

                    <div className="detail-grid">
                      <p><span>Nome</span><strong>{selectedOrder.details.customer.name || 'Não informado'}</strong></p>
                      <p><span>Telefone / WhatsApp</span><strong>{selectedOrder.details.customer.phone || 'Não informado'}</strong></p>
                      <p><span>E-mail</span><strong>{selectedOrder.details.customer.email || 'Não informado'}</strong></p>
                      <p><span>CPF / CNPJ</span><strong>{selectedOrder.details.customer.document || 'Não informado'}</strong></p>
                    </div>
                  </section>

                  {selectedOrder.masterCustomer && (
                    <section className="detail-section">
                      <h3>Cadastro do cliente</h3>

                      <div className="detail-grid">
                        <p><span>Nome</span><strong>{selectedOrder.masterCustomer.name}</strong></p>
                        <p><span>CPF / CNPJ</span><strong>{selectedOrder.masterCustomer.document || 'Não informado'}</strong></p>
                      </div>
                    </section>
                  )}

                  <section className="detail-section">
                    <h3>Endereço de entrega</h3>

                    <div className="detail-grid">
                      <p><span>CEP</span><strong>{selectedOrder.details.address.postalCode || 'Não informado'}</strong></p>
                      <p><span>Logradouro</span><strong>{selectedOrder.details.address.street || 'Não informado'}, {selectedOrder.details.address.number || 'S/N'}</strong></p>
                      <p><span>Complemento</span><strong>{selectedOrder.details.address.complement || 'Não informado'}</strong></p>
                      <p><span>Bairro</span><strong>{selectedOrder.details.address.neighborhood || 'Não informado'}</strong></p>
                      <p><span>Cidade / UF</span><strong>{[selectedOrder.details.address.city, selectedOrder.details.address.state].filter(Boolean).join(' / ') || 'Não informado'}</strong></p>
                    </div>
                  </section>

                  <section className="detail-section">
                    <h3>Produtos do pedido</h3>

                    <div className="detail-products">
                      {selectedOrder.details.items.map((item, index) => {
                        const itemTotal = Math.max(
                          0,
                          parseMoney(item.quantity) * parseMoney(item.unitPrice) -
                          parseMoney(item.discount),
                        )

                        return (
                          <div className="detail-product" key={index}>
                            <div>
                              <strong>{item.productName || 'Produto sem nome'}</strong>
                              <span>SKU: {item.sku || 'Não informado'}</span>
                              <span>Quantidade: {item.quantity}</span>
                            </div>

                            <strong>{currency(itemTotal)}</strong>
                          </div>
                        )
                      })}
                    </div>
                  </section>
                </>
              ) : (
                <p className="detail-no-data">
                  Este pedido não possui informações detalhadas.
                </p>
              )}

              <section className="detail-section">
                <h3>Histórico</h3>

                {eventsLoading && <p className="status-hint">Carregando histórico...</p>}

                {!eventsLoading && eventsError && (
                  <p className="status-hint">{eventsError}</p>
                )}

                {!eventsLoading && !eventsError && events.length === 0 && (
                  <p className="status-hint">Nenhum registro no histórico.</p>
                )}

                {!eventsLoading && !eventsError && events.length > 0 && (
                  <ol className="order-history">
                    {[...events].reverse().map((historyEvent) => {
                      const changeLines = describeChanges(historyEvent.changes)
                      const performedBy = historyEvent.performedBy

                      return (
                        <li key={historyEvent.id} className="order-history-item">
                          <div className="order-history-heading">
                            <strong>{historyEvent.title}</strong>
                            <span>{formatDateTime(historyEvent.occurredAt)}</span>
                          </div>

                          {historyEvent.description && (
                            <p>Motivo: {historyEvent.description}</p>
                          )}

                          {changeLines.length > 0 && (
                            <ul>
                              {changeLines.map((line) => (
                                <li key={line}>{line}</li>
                              ))}
                            </ul>
                          )}

                          {performedBy && (
                            <small>
                              Responsável:{' '}
                              {performedBy.name ?? `usuário ${performedBy.userId}`}
                            </small>
                          )}
                        </li>
                      )
                    })}
                  </ol>
                )}
              </section>
            </div>

            <div className="order-detail-actions">
              <button
                type="button"
                className="cancel-order-button"
                onClick={closeOrderDetails}
                disabled={statusSaving}
              >
                Fechar
              </button>

              <button
                type="button"
                className="confirm-order-button"
                disabled={
                  !selectedOrder.details ||
                  selectedOrder.status === 'Cancelado' ||
                  selectedOrder.status === 'Status desconhecido' ||
                  statusSaving
                }
                onClick={() => handleEditOrder(selectedOrder)}
              >
                Editar pedido
              </button>
            </div>
          </section>
        </div>
      )}
    </div>
  )
}
