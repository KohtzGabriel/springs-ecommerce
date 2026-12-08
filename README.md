# Springs — E-commerce de veículos

Loja de veículos com API Java/Quarkus e interface Angular. O catálogo é público. Clientes podem criar conta pela loja e a gestão exige o perfil `ADMINISTRADOR`.

- `backend/`: API Quarkus, PostgreSQL e integração de consulta de CEP com fallback manual.
- `frontend/`: aplicação Angular para gestão da loja, login e catálogo.
- `keycloak/`: instalação local no Windows, configuração do realm e tema Springs.

## Keycloak local no Windows

O script usa o JDK 25 em `JAVA_HOME` e o `psql.exe` no PATH. Na primeira execução, configure `POSTGRES_USER` e `POSTGRES_PASSWORD` no terminal com uma conta PostgreSQL local capaz de criar a base e a função dedicadas ao Keycloak.

```powershell
.\keycloak\Start-LocalKeycloak.ps1
```

O Keycloak escuta em [localhost:8180](http://localhost:8180). O script instala a distribuição oficial em `%LOCALAPPDATA%\Springs\Keycloak`, usa a base `springs_keycloak` e grava os segredos da aplicação em `backend/.env`, que fica fora do Git. As credenciais locais de administração ficam em `local.json` no diretório da instalação.

## Backend de demonstração

Crie a base local `ecommerce_veiculos_demo` com a conta da aplicação como proprietária. Configure `DEMO_DB_PASSWORD` com a senha da conta da aplicação. Use `DEMO_DB_URL` e `DEMO_DB_USERNAME` para escolher outra conexão dedicada. O perfil `demo` atualiza o esquema e prepara os dados de apresentação e as contas no Keycloak.

```powershell
createdb -U postgres -O topicos2 ecommerce_veiculos_demo
cd backend
./mvnw.cmd -Dquarkus.profile=demo quarkus:dev
```

O Quarkus usa a porta 8081 em desenvolvimento e demonstração. As credenciais abaixo são apenas para o perfil local de demonstração.

| Perfil | E-mail | Senha de demonstração |
| --- | --- | --- |
| Cliente | `cliente@demo.veiculos.local` | `DemoCliente@2026` |
| Administrador | `admin@demo.veiculos.local` | `DemoAdmin@2026!` |

Para alterar as senhas na primeira carga, defina `APP_DEMO_DATA_CLIENT_PASSWORD` e `APP_DEMO_DATA_ADMIN_PASSWORD`. A política do realm exige pelo menos 15 caracteres. Para bases preexistentes, a migração `V3__vincula_usuarios_ao_keycloak.sql` adiciona o vínculo. As contas legadas precisam de provisionamento explícito no Keycloak.

Endpoints principais:

- `GET /auth/login` e `GET /auth/cadastro` iniciam a navegação por OpenID Connect.
- `GET /auth/me` consulta a sessão. `POST /auth/refresh` permite consultá-la com renovação pelo Quarkus. `POST /auth/logout` encerra a sessão.
- `GET /catalogo/veiculos` lista veículos disponíveis.
- Rotas de gestão ficam sob `/admin` e exigem perfil `ADMINISTRADOR`.
- `GET /ceps/{cep}` consulta a ViaCEP; indisponibilidade não impede o preenchimento manual.

## Frontend

```powershell
cd frontend
npm start
```

O Angular fica em [localhost:4200](http://localhost:4200). Use [Cliente](http://localhost:4200/cliente/login) para entrar ou criar uma conta e [Administrador](http://localhost:4200/admin/login) para entrar na gestão. O proxy do Angular encaminha `/auth` e `/api` ao Quarkus.

Se a ViaCEP estiver indisponível, a tela mantém logradouro, número, bairro, cidade e UF editáveis para o preenchimento manual. Cidade e UF são persistidas diretamente no endereço.

## Verificação

```powershell
cd backend
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.2'
./mvnw.cmd test

cd ..\frontend
npm test -- --watch=false
npm run build
```


## Reservas e pedidos

O cliente reserva um veículo no catálogo e acompanha o pedido em Meus pedidos. A reserva expira após três dias. A rotina verifica vencimentos a cada minuto e recupera reservas vencidas depois de uma reinicialização. Aplique a migração V4 antes de iniciar a aplicação em bancos existentes.
