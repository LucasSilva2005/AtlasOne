# AtlasOne

<p align="center">
  <strong>Logística inteligente. Operações sob controle.</strong>
</p>

<p align="center">
  Plataforma SaaS de gestão logística desenvolvida para conectar pedidos, operações e entregas em um único ambiente.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/status-em%20desenvolvimento-087bff?style=for-the-badge" alt="Status: Em desenvolvimento" />
  <img src="https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21" />
  <img src="https://img.shields.io/badge/Spring%20Boot-4.1.2-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot" />
  <img src="https://img.shields.io/badge/React-19-61DAFB?style=for-the-badge&logo=react&logoColor=black" alt="React" />
  <img src="https://img.shields.io/badge/TypeScript-6-3178C6?style=for-the-badge&logo=typescript&logoColor=white" alt="TypeScript" />
  <img src="https://img.shields.io/badge/PostgreSQL-Supabase-3FCF8E?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL" />
</p>

---

## Sobre o projeto

O **AtlasOne** é um projeto de SaaS (Software as a Service) focado na gestão logística de operações de e-commerce com frota própria.

A proposta é centralizar o fluxo logístico em uma única plataforma, permitindo que empresas tenham maior controle sobre seus pedidos, entregas, motoristas e operações.

Mais do que acompanhar entregas, o objetivo é conectar todas as etapas da operação logística, desde a preparação do pedido até a confirmação de recebimento pelo cliente.

### O problema

Operações de e-commerce frequentemente precisam lidar com informações espalhadas entre diferentes sistemas, controles manuais, comunicação descentralizada e pouca visibilidade sobre o andamento das entregas.

O AtlasOne nasce com o propósito de reduzir essa fragmentação e oferecer uma visão centralizada da operação.

### A proposta

Uma plataforma com três frentes principais:

- **Painel administrativo:** gerenciamento e acompanhamento da operação logística.
- **Aplicativo do motorista:** acesso às entregas, organização das rotas e atualização dos status.
- **Rastreamento público:** acompanhamento da entrega pelo cliente através de um link exclusivo, sem necessidade de criar uma conta.

---

## Objetivos da plataforma

O AtlasOne está sendo desenvolvido com foco nas seguintes capacidades:

| Área | Objetivo |
|---|---|
| Gestão de pedidos | Centralizar os pedidos recebidos pela operação |
| Gestão de entregas | Organizar e acompanhar as entregas |
| Gestão de motoristas | Controlar usuários e atribuições operacionais |
| Planejamento de rotas | Organizar sequências de entregas |
| Rastreamento | Disponibilizar acompanhamento público |
| Integrações | Conectar sistemas de e-commerce e gestão |
| Indicadores | Oferecer visibilidade sobre o desempenho logístico |

Essas capacidades representam a visão de produto. Nem todas estão implementadas na versão atual.

---

## Arquitetura

O projeto está organizado em uma arquitetura separada por responsabilidades.

```mermaid
flowchart TD
    A["Painel Administrativo"] --> D["API AtlasOne"]
    B["Aplicativo do Motorista"] --> D
    C["Rastreamento Público"] --> D
    D --> E["Spring Boot"]
    E --> F["PostgreSQL / Supabase"]
    E --> G["Autenticação JWT"]
    E --> H["Integrações futuras"]
```

### Componentes

**Frontend**

Responsável pela interface web administrativa e pela experiência de utilização da plataforma.

**Backend**

Responsável pelas regras de negócio, autenticação, processamento de requisições e comunicação com o banco de dados.

**Banco de dados**

Responsável pela persistência das informações e pelo isolamento dos dados das organizações.

**Integrações**

Camada planejada para conectar plataformas externas e serviços utilizados nas operações de e-commerce.

---

## Tecnologias utilizadas

### Backend

| Tecnologia | Utilização |
|---|---|
| Java 21 | Linguagem principal |
| Spring Boot 4.1.2 | Framework da aplicação |
| Spring Security | Segurança e autenticação |
| JWT | Autenticação baseada em tokens |
| Spring Data JPA | Persistência e acesso a dados |
| PostgreSQL | Banco de dados relacional |
| Supabase | Infraestrutura PostgreSQL |
| Flyway | Controle de versões do banco |
| Maven | Gerenciamento de dependências |
| Spring Boot Actuator | Monitoramento da aplicação |

### Frontend

| Tecnologia | Utilização |
|---|---|
| React 19 | Construção da interface |
| TypeScript 6 | Tipagem estática |
| Vite 8 | Ambiente de desenvolvimento e build |
| React Router | Navegação |
| Lucide React | Ícones |
| Recharts | Gráficos e visualização de dados |
| CSS | Estilização da interface |

### Infraestrutura

- Git e GitHub para versionamento.
- Supabase para banco de dados PostgreSQL.
- Docker e Docker Compose para suporte à conteinerização.

---

## Estrutura do repositório

```text
AtlasOne/
│
├── backend/
│   └── atlasone-api/
│       ├── src/
│       │   ├── main/
│       │   │   ├── java/com/atlasone/api/
│       │   │   │   ├── auth/           # login, refresh token e rotação
│       │   │   │   ├── bootstrap/      # cadastro inicial (organização e admin)
│       │   │   │   ├── common/         # segurança, validação, documentos fiscais e erros
│       │   │   │   ├── customer/       # clientes
│       │   │   │   ├── delivery/       # entregas (somente leitura, usada pelos pedidos)
│       │   │   │   ├── order/          # pedidos, itens, status e histórico
│       │   │   │   ├── organization/
│       │   │   │   └── user/
│       │   │   │
│       │   │   └── resources/
│       │   │       └── db/migration/   # V1 a V10 (Flyway)
│       │   │
│       │   └── test/
│       │
│       ├── .env.example
│       ├── .env.staging.example
│       ├── Dockerfile
│       ├── mvnw
│       ├── mvnw.cmd
│       ├── pom.xml
│       └── run.ps1
│
├── frontend/
│   ├── public/
│   └── src/
│       ├── contexts/      # sessão e autenticação (AuthProvider, useAuth)
│       ├── layouts/
│       ├── pages/         # Login, Dashboard e Pedidos
│       ├── services/      # cliente HTTP, autenticação, clientes e pedidos
│       ├── App.tsx
│       ├── App.css
│       ├── index.css
│       └── main.tsx
│
├── documentation/   # reservado (vazio)
├── infrastructure/  # reservado (vazio)
├── mobile/          # reservado para o app do motorista (vazio)
├── docker-compose.yml
└── README.md
```

As pastas `documentation/`, `infrastructure/` e `mobile/` existem apenas localmente e ainda não têm conteúdo. O mesmo vale para os pacotes `integration/` e `route/` do backend: são estruturas reservadas, sem código.

---

## Banco de dados

O AtlasOne utiliza PostgreSQL, com o Supabase como infraestrutura de banco de dados.

As alterações estruturais são controladas pelo Flyway, através de migrations versionadas.

### Histórico de migrations

| Versão | Estrutura |
|---|---|
| V1 | Tabelas principais |
| V2 | Clientes e pedidos |
| V3 | Itens de pedidos e eventos |
| V4 | Entregas e volumes |
| V5 | Atribuições de motoristas e rotas |
| V6 | Regras de rotas e atribuições |
| V7 | Autenticação de usuários |
| V8 | Tokens de atualização de sessão |
| V9 | Observações dos pedidos |
| V10 | Documento (CPF/CNPJ) do destinatário no pedido |

**Importante:** migrations já aplicadas não devem ser editadas. Novas alterações no banco devem ser adicionadas através de novas migrations.

---

## Segurança e autenticação

A autenticação utiliza Spring Security e JWT.

A estrutura atual contempla:

- Autenticação de usuários.
- Senhas armazenadas com hash.
- Tokens de acesso.
- Estrutura de refresh tokens.
- Rotação de refresh tokens.
- Organização associada aos usuários.

O projeto segue uma arquitetura multi-tenant: os dados operacionais devem ser isolados por organização.

### Modelo de usuários

Os usuários pertencem a uma organização e possuem papéis de acesso.

A estrutura contempla administradores e motoristas.

Os clientes finais não precisam de contas na plataforma. O modelo de produto prevê o acesso ao rastreamento por meio de um link público exclusivo associado à entrega.

---

## Executando o projeto localmente

### Pré-requisitos

Antes de iniciar, tenha instalado:

- Git
- Java 21
- Node.js
- npm
- Acesso a um banco PostgreSQL compatível

### 1. Clonar o repositório

```bash
git clone https://github.com/LucasSilva2005/AtlasOne.git
```

```bash
cd AtlasOne
```

### 2. Configurar o backend

Entre na pasta:

```bash
cd backend/atlasone-api
```

Crie o arquivo de ambiente:

```powershell
Copy-Item .env.example .env
```

Configure no arquivo `.env` os dados de conexão do PostgreSQL:

```env
DB_HOST=seu_host
DB_PORT=5432
DB_NAME=postgres
DB_USER=seu_usuario
DB_PASSWORD=sua_senha
JWT_SECRET=seu_segredo_criptografico
```

O segredo JWT deve ser forte, aleatório e mantido em sigilo.

O arquivo `.env` não deve ser enviado ao GitHub.

Para iniciar o backend no Windows:

```powershell
.\run.ps1
```

O script carrega as variáveis de ambiente, configura a conexão JDBC e inicia a aplicação através do Maven Wrapper.

A API utiliza a porta `8080` por padrão.

### 3. Configurar o frontend

Abra outro terminal e entre na pasta:

```bash
cd frontend
```

Instale as dependências:

```bash
npm install
```

Inicie o ambiente de desenvolvimento:

```bash
npm run dev
```

A interface estará disponível em:

```text
http://localhost:5173
```

### 4. Validar o frontend

Executar a análise estática:

```bash
npm run lint
```

Gerar o build de produção:

```bash
npm run build
```

Visualizar o build:

```bash
npm run preview
```

---

## API

A API segue o padrão REST e utiliza versionamento de rotas.

Prefixo:

```text
/api/v1
```

### Endpoints disponíveis na implementação atual

| Método | Endpoint | Descrição |
|---|---|---|
| POST | `/api/v1/auth/login` | Autenticação de usuário |
| POST | `/api/v1/auth/refresh` | Renovação do token de acesso |
| POST | `/api/v1/auth/logout` | Encerra a sessão do refresh token informado (sempre `204`) |
| GET | `/api/v1/customers` | Lista os clientes da organização |
| POST | `/api/v1/customers/by-document` | Busca o cliente da organização por CPF/CNPJ, enviado no corpo `{"document": "..."}` (formulário de pedido) |
| GET | `/api/v1/customers/{id}` | Detalha um cliente |
| POST | `/api/v1/customers` | Cadastra um cliente |
| PUT | `/api/v1/customers/{id}` | Atualiza um cliente |
| GET | `/api/v1/orders` | Lista os pedidos da organização, com itens |
| GET | `/api/v1/orders/{id}` | Detalha um pedido |
| POST | `/api/v1/orders` | Cadastra um pedido (totais calculados no servidor) |
| PUT | `/api/v1/orders/{id}` | Atualiza um pedido; os itens são atualizados pelo `id` |
| PATCH | `/api/v1/orders/{id}/status` | Altera o status de um pedido |
| GET | `/api/v1/orders/{id}/events` | Histórico do pedido |
| GET | `/actuator/health` | Verificação de saúde da aplicação |

### Sessão e autenticação

- **Login:** credenciais inválidas recebem `401` com a mesma mensagem, exista ou não a empresa ou o usuário (a senha é sempre verificada com BCrypt, inclusive contra um hash fictício, para não revelar e-mails cadastrados pelo tempo de resposta).
- **Limite de tentativas:** 5 falhas por empresa + e-mail ou 20 falhas por IP em 15 minutos bloqueiam novas tentativas até o fim da janela, com `429` e cabeçalho `Retry-After`. Um login bem-sucedido zera a contagem da conta. O limite fica em memória: não é compartilhado entre instâncias e é zerado ao reiniciar a API. O IP é o da conexão; atrás de um proxy, configure `server.forward-headers-strategy` somente se o proxy for confiável.
- **Renovação (`/auth/refresh`):** cada uso troca o refresh token por um novo. Token desconhecido, expirado, reutilizado ou de usuário/empresa inativos recebe `401` com a mesma mensagem. Reuso de um token já trocado revoga a sessão inteira. Essas revogações são gravadas no banco antes da resposta.
- **Logout (`/auth/logout`):** recebe `{"refreshToken": "..."}`, não exige access token e responde `204` sempre, sem revelar se o token existia. O access token já emitido continua válido até expirar (no máximo 15 minutos). O frontend encerra a sessão local mesmo se a API estiver indisponível e avisa as outras abas abertas.
- **Erros da camada de segurança:** `401` e `403` gerados antes dos controllers seguem o mesmo formato `ProblemDetail` das demais respostas.

Com exceção do login, da renovação de token, do logout e do health check, todos os endpoints exigem o token de acesso no cabeçalho `Authorization: Bearer <token>`. Os dados são sempre filtrados pela organização presente no token. Token sem usuário (`sub`) válido recebe `401`; token sem `organization_id` válido recebe `403`.

### Status dos pedidos

| Código | Exibição | Pode ir para |
|---|---|---|
| `pending` | Recebido | `picking`, `cancelled` |
| `picking` | Em separação | `ready`, `pending`, `cancelled` |
| `ready` | Pronto para envio | `picking`, `cancelled` |
| `cancelled` | Cancelado | — |

O cancelamento exige um motivo (`reason`). Cada mudança de status fica registrada no histórico do pedido (`order_events`), com o usuário responsável, o status anterior, o novo status e o motivo.

### Regras de edição e de status

Somente os perfis `admin` e `operator` podem consultar, criar e editar pedidos (inclusive listagem, detalhe e histórico), alterar seus status e consultar ou gerenciar clientes (`/api/v1/customers`). O perfil `driver` recebe `403`. Ele deverá receber os dados de clientes necessários às entregas por endpoints operacionais próprios, que ainda serão criados.

#### Clientes

O cadastro e a edição de clientes recebem somente `name`, `document`, `phone`, `email` e `notes`. O `id` é gerado pelo servidor, a organização vem sempre do token e `status`, `createdAt` e demais campos internos não podem ser enviados pelo corpo. Na edição, o cliente é carregado pelo `id` **e** pela organização do token: cliente de outra organização recebe `404`, sem gravação. A busca por documento usa `POST /api/v1/customers/by-document` para que o CPF/CNPJ não apareça na URL nem em logs de acesso: documento inválido recebe `400`, cliente não encontrado `404` e o perfil `driver` `403`.

Clientes antigos podem ter um documento gravado antes da validação de dígitos. Enquanto o documento não for alterado (mesmo valor, com ou sem máscara), ele é preservado e o restante do cadastro pode ser editado. Um documento novo ou alterado passa pela validação completa. A mesma regra vale para o documento do destinatário do pedido.

Campos com limite de tamanho no banco são validados antes da gravação (por exemplo: nome do cliente e do destinatário até 150 caracteres, estado até 100, país com 2 letras). Valores acima do limite ou obrigatórios ausentes recebem `400` com a mensagem do campo.

CPF e CNPJ, inclusive o CNPJ alfanumérico (12 caracteres alfanuméricos e 2 dígitos verificadores), são aceitos com ou sem máscara. A API remove apenas os separadores (`.`, `-`, `/` e espaços), converte letras para maiúsculas e valida os dígitos verificadores. Documentos inválidos recebem `400`, e documentos já cadastrados recebem `409`, inclusive quando duas gravações simultâneas usam o mesmo documento.

#### Cadastro do cliente x destinatário do pedido

O cadastro do cliente (`customers`) e o destinatário do pedido são dados separados:

- **Destinatário (snapshot do pedido):** nome, CPF/CNPJ (`recipientDocument`), telefone, e-mail e endereço gravados no próprio pedido, como estavam no momento da venda.
- **Cadastro do cliente:** nunca é alterado por um pedido. Ele só é alterado pela área de clientes (`PUT /api/v1/customers/{id}`).

Na criação, o pedido é vinculado a um cliente de uma destas formas:

1. `customerId`: cliente já cadastrado, associado sem alteração.
2. Bloco `customer` (`name`, `document`, `phone`, `email`): se já existir um cliente da organização com o mesmo documento, ele é associado sem alteração. Caso contrário, um novo cliente é cadastrado **na mesma transação** do pedido: se o pedido for recusado, o cadastro também é desfeito.

Campos do destinatário não informados na criação são completados com os dados do cliente. O CPF/CNPJ do cliente só é copiado para o pedido se for válido (normalizado, sem máscara); um documento antigo inválido não é copiado e não impede o pedido. O formulário consulta `POST /api/v1/customers/by-document` ao sair do campo de documento para mostrar o cliente já cadastrado. O histórico de criação registra em `changes.customer.created` se o cliente foi cadastrado junto com o pedido (`true`) ou se o pedido foi vinculado a um cliente existente (`false`), sem dados pessoais.

Um `externalOrderId` já usado na mesma origem recebe `409`, tanto na verificação da aplicação quanto em gravações simultâneas detectadas pelo banco.

Na edição, o bloco `customer` não é aceito (`400`) e o cadastro do cliente nunca é alterado: só os dados do destinatário no pedido mudam. O formulário mantém o vínculo com o cliente; pela API, a troca do cliente vinculado (`customerId`, sempre da mesma organização) só é aceita com o pedido em Recebido e sem entregas não canceladas. Para dados pessoais do destinatário (nome, documento, telefone, e-mail e endereço), o histórico registra apenas **quais campos** mudaram, sem os valores. Dados operacionais (valores e número do pedido) mantêm o valor anterior e o novo. As observações são gravadas normalmente no pedido, mas o histórico exibido pela API informa apenas que foram alteradas (`{"changed": true}`), sem o conteúdo.

Edição e mudança de status bloqueiam o pedido no banco (`SELECT ... FOR UPDATE`), então duas operações simultâneas não sobrescrevem uma à outra.

Sem entregas não canceladas vinculadas ao pedido:

| Status | O que pode ser editado |
|---|---|
| Recebido | Produtos, quantidades, cliente vinculado, valores, destinatário (nome, documento, contato, endereço) e observações |
| Em separação | Somente telefone, e-mail, endereço do destinatário e observações |
| Pronto para envio | Somente telefone, e-mail, endereço do destinatário e observações |
| Cancelado | Nada |

Com qualquer entrega não cancelada (`available`, `accepted`, `in_route`, `delivered` ou `failed`), **somente as observações** podem ser editadas, em qualquer status, mesmo que alguns produtos ainda não tenham sido distribuídos e mesmo que se tente trocar o cliente vinculado. Entregas canceladas não bloqueiam. A API informa `hasActiveDeliveries` em cada pedido, e o formulário bloqueia os campos e mostra o motivo.

- A origem do pedido (`source` e `externalOrderId`) não muda depois da criação.
- Pedidos importados (origem diferente de `manual`) preservam produtos, valores, cliente e **todos os dados do destinatário** (nome, documento, contato e endereço) como recebidos, em qualquer status. Somente as observações podem ser editadas. A preservação dos dados fiscais originais ficará em uma entidade própria de NF-e, ainda não implementada.
- Os itens são atualizados pelo `id`, sem apagar e recriar. Um item já distribuído em entregas não pode ser removido nem trocado, e sua quantidade não pode ficar abaixo do total distribuído.
- Com entregas não canceladas, apenas as observações podem ser editadas, porque cada entrega guarda a própria cópia do contato e do endereço.
- Em separação e pronto para envio, o nome e o CPF/CNPJ do destinatário, os produtos, as quantidades, os valores e o cliente vinculado ficam bloqueados.
- Descrição e unidade dos itens são preservadas: o formulário reenvia os valores recebidos da API, então editar só as observações ou o contato não altera os itens.
- Preço unitário zero é aceito (brinde); preço negativo é recusado, e a quantidade deve ser maior que zero.
- O pedido não pode ser cancelado enquanto tiver entregas não canceladas. Entregas em rota ou concluídas bloqueiam o cancelamento definitivamente.
- Com entregas não canceladas, o pedido também não pode voltar de etapa.
- As correções feitas durante a separação ficam no histórico (dados pessoais do destinatário apenas pelo nome do campo).

Os demais módulos da plataforma estão em desenvolvimento.

---

## Identidade visual

O AtlasOne possui uma identidade visual baseada em tecnologia, confiança e simplicidade.

| Elemento | Cor |
|---|---|
| Fundo principal | `#071426` |
| Azul tecnológico | `#087BFF` |
| Superfícies secundárias | `#152238` |
| Tipografia e contraste | `#FFFFFF` |

A proposta visual busca transmitir uma experiência profissional, moderna e objetiva.

---

## Roadmap

O desenvolvimento está organizado em etapas para construir uma base sólida antes de ampliar as funcionalidades.

Uma funcionalidade só é marcada como concluída quando funciona de ponta a ponta. Uma tela visual sem integração não conta como concluída.

### Concluído

- [x] Estrutura do repositório, backend Spring Boot e conexão com PostgreSQL / Supabase
- [x] Migrations V1 a V10 (organizações, usuários, clientes, pedidos, itens, eventos, entregas, volumes, atribuições, rotas e refresh tokens)
- [x] Autenticação JWT com refresh token, rotação e revogação da família no reuso
- [x] Tela de login, rotas protegidas e renovação automática da sessão
- [x] Integração do frontend com o backend e das rotas do React Router com o layout
- [x] Gestão de pedidos ponta a ponta (cadastro, edição com travas, status e histórico)
- [x] Testes unitários e de controller do backend, incluindo autenticação (sem Spring Context completo nem PostgreSQL real)

### Parcialmente implementado

- [ ] Clientes: API completa; no frontend existe apenas a busca por documento no formulário de pedido (sem tela de clientes)
- [ ] Entregas: tabelas e consulta usada pelos pedidos; sem criação de entregas nem tela
- [ ] Rotas e motoristas: somente o esquema do banco (V5/V6); sem código no backend e telas provisórias
- [ ] Dashboard: interface pronta, mas com dados fictícios
- [ ] Sessão: logout por sessão e limite de tentativas no login implementados; faltam "sair de todos os dispositivos", limpeza periódica de tokens expirados e um limite de tentativas compartilhado entre instâncias
- [ ] Rastreamento público: rota liberada na configuração de segurança, sem implementação

### Não iniciado

- [ ] Gestão de organizações e usuários
- [ ] Planejamento e acompanhamento de rotas
- [ ] Integração com Bling e emissão/armazenamento de NF-e
- [ ] Notificações e comunicação com clientes (WhatsApp)
- [ ] Aplicativo do motorista
- [ ] Indicadores e relatórios operacionais com dados reais
- [ ] Testes de integração com PostgreSQL real, testes de frontend e CI
- [ ] Preparação para produção (CORS e URL da API por ambiente, RLS no Supabase, Docker sem root)

O roadmap representa a direção planejada do projeto e poderá ser atualizado conforme a evolução do desenvolvimento.

---

## Princípios do projeto

O desenvolvimento do AtlasOne é guiado por alguns princípios:

**Organização:** código estruturado e responsabilidades bem definidas.

**Escalabilidade:** arquitetura preparada para atender diferentes organizações.

**Segurança:** proteção de credenciais, sessões e dados operacionais.

**Integração:** capacidade de comunicação com diferentes sistemas.

**Usabilidade:** interfaces claras e processos operacionais objetivos.

**Evolução contínua:** implementação incremental, com validação a cada etapa.

---

## Status do desenvolvimento

O AtlasOne está em fase de desenvolvimento.

A autenticação, a gestão de pedidos e a API de clientes já funcionam de ponta a ponta, com frontend integrado ao backend. Entregas, motoristas e rotas estão em desenvolvimento.

### Limitações atuais

- As telas de **Entregas**, **Motoristas**, **Rotas** e **Configurações** são provisórias (placeholders).
- O **dashboard** exibe dados fictícios.
- O `docker-compose.yml` sobe a API com o perfil `development`; não é uma configuração de produção.
- O frontend chama a API em `http://localhost:8080` e o CORS aceita somente `http://localhost:5173`.
- O build do frontend gera um pacote acima de 500 kB (melhoria de performance futura).

### Testes

O backend possui 279 testes unitários e de controller (JUnit), executados com `.\mvnw.cmd test`. Há também o teste `AtlasoneApiApplicationTests.contextLoads`, que sobe a aplicação completa e só passa com as variáveis de conexão do banco configuradas (como faz o `run.ps1`). Os 279 testes não sobem o contexto Spring completo (apenas um deles sobe os beans de autenticação, sem banco, para garantir que o Spring consegue criá-los) nem usam um PostgreSQL real, portanto não validam migrations, triggers e constraints do banco, nem a semântica real de transação e bloqueio (`FOR UPDATE`) da rotação de tokens. O frontend ainda não possui testes automatizados; a validação é feita com `npm run lint` e `npm run build`.

---

## Repositório

<p align="center">
  <a href="https://github.com/LucasSilva2005/AtlasOne">
    <strong>github.com/LucasSilva2005/AtlasOne</strong>
  </a>
</p>

---

<p align="center">
  <strong>AtlasOne</strong>
  <br />
  Logística inteligente. Operações sob controle.
  <br />
  <sub>Projeto em desenvolvimento.</sub>
</p>
