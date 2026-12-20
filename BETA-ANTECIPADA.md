# Bombi Beta Antecipada — acesso privado

Esta branch gera uma edição separada do Bombi 3.1.6, com pacote Android próprio e tela de login obrigatória.

## Como o acesso funciona
- O app não tem cadastro público.
- O participante recebe um nome de usuário e uma senha diretamente do responsável pela Beta.
- A senha é armazenada no banco somente como hash bcrypt.
- O app mantém o token de sessão apenas em memória e valida a sessão novamente ao voltar ao app.
- Bloquear uma conta revoga as sessões existentes no servidor.
- A chave administrativa do Supabase nunca é incluída no APK.

## Gerenciar participantes pelo Supabase
No projeto **Bombi**, abra SQL Editor. Para criar uma conta:

```sql
select public.bombi_beta_create_account('usuario_teste', 'uma-senha-forte');
```

Para listar as contas:

```sql
select username, is_active, created_at
from public.bombi_beta_accounts
order by created_at desc;
```

Para bloquear (também revoga sessões ativas):

```sql
select public.bombi_beta_set_active('usuario_teste', false);
```

Para liberar novamente:

```sql
select public.bombi_beta_set_active('usuario_teste', true);
```

Use senhas diferentes por participante e compartilhe cada credencial em particular. Não coloque senhas reais em arquivos do repositório.

## Edge Function
A função `bombi-beta-auth` foi implantada no projeto. Para habilitar também os endpoints administrativos `admin-create` e `admin-set-active`, defina um segredo `BOMBI_BETA_ADMIN_KEY` em Edge Functions → Secrets. Não reutilize senha de participante como chave administrativa.

## Build
Workflow: `.github/workflows/main.yml`
Artefato esperado: `Bombi-Beta-Antecipada-3.1.6`
