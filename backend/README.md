# Bombi Beta Access API (Supabase)

Este diretório contém o backend inicial do acesso beta do Bombi. Ele usa Supabase Auth + PostgreSQL + Edge Functions. Nenhuma senha administrativa ou chave secreta deve ser colocada no APK.

## O que já está preparado
- Login por **nome de usuário + senha** (o backend converte o usuário em um identificador interno de Auth).
- Solicitação pública de acesso beta.
- Administração protegida para criar, listar, bloquear, reativar e remover usuários.
- Tabela de perfis e solicitações com Row Level Security (RLS).
- Senhas gerenciadas pelo Supabase Auth; o Bombi nunca armazena nem recebe hashes de senha.

## O que ainda depende de você
Não existe servidor público criado nem credenciais de projeto neste repositório. Para colocar online, crie um projeto Supabase em https://supabase.com/dashboard e siga os passos abaixo. Não compartilhe a `service_role key` comigo nem a coloque no aplicativo.

## Configuração

1. Crie um projeto Supabase e anote o **Project URL**, **anon/public key** e **service_role key**.
2. No SQL Editor do Supabase, execute o conteúdo de `supabase/migrations/202612090001_bombi_beta_access.sql`.
3. Instale a Supabase CLI em um computador e faça login:
   ```bash
   npx supabase login
   npx supabase link --project-ref SEU_PROJECT_REF
   ```
4. Configure os segredos das Edge Functions:
   ```bash
   npx supabase secrets set SUPABASE_URL=https://SEU_PROJECT_REF.supabase.co
   npx supabase secrets set SUPABASE_ANON_KEY=SUA_ANON_KEY
   npx supabase secrets set SUPABASE_SERVICE_ROLE_KEY=SUA_SERVICE_ROLE_KEY
   ```
5. Publique as funções:
   ```bash
   npx supabase functions deploy beta-login --no-verify-jwt
   npx supabase functions deploy beta-request --no-verify-jwt
   npx supabase functions deploy admin-users
   ```

## Criar o primeiro administrador

1. No Supabase Dashboard, abra Authentication → Users → Add user.
2. Crie o usuário administrador com e-mail no formato `admin@accounts.bombi.app`, senha forte e confirmação de e-mail ativada.
3. Copie o UUID desse usuário.
4. No SQL Editor, execute (substitua o UUID e escolha um nome de usuário):
   ```sql
   insert into public.profiles (id, username, role, is_active)
   values ('UUID_DO_ADMIN', 'SEU_USUARIO_ADMIN', 'admin', true);
   ```
5. Entre no Bombi usando esse nome de usuário e a senha definida no Dashboard. Use a função administrativa para criar os usuários beta.

O domínio `accounts.bombi.app` é apenas um identificador interno de login; não é necessário receber e-mail nele. A criação de usuários pelo painel administrativo confirma essa identidade automaticamente.

## Endpoints

Base URL: `https://SEU_PROJECT_REF.supabase.co/functions/v1`

- `POST /beta-login`: `{"username":"nome","password":"senha"}` → devolve sessão Supabase se o acesso estiver ativo.
- `POST /beta-request`: `{"username":"nome","contact_email":"opcional","message":"opcional"}` → registra solicitação pendente.
- `POST /admin-users`: requer `Authorization: Bearer ACCESS_TOKEN` de um administrador. Ações: `list`, `create`, `set_active`, `delete`.

## Importante para integrar ao Android

O APK deve conter somente o Project URL e a anon/public key (a chave pública). Nunca incluir `service_role key`. O app deve guardar a sessão com armazenamento seguro, validar a sessão ao abrir e encerrar a sessão ao sair. A tela de login precisa chamar `beta-login`; o painel de administração chama `admin-users` com o token do administrador.

O backend está escrito e versionado, mas só estará online depois que você criar o projeto Supabase, configurar os segredos e publicar as funções. O app Android ainda precisa ser conectado a esses endpoints em uma etapa própria.
