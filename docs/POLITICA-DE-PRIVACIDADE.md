# Política de Privacidade — Bombi Cat Mobile (Beta)

**Versão 1.0 — 20 de dezembro de 2026**

Esta política descreve o tratamento de dados identificado no código da versão beta atual e deve ser atualizada se os fluxos mudarem.

## 1. Dados tratados

### Credenciais e acesso beta
Ao entrar na beta, o aplicativo envia o nome de usuário e a senha informados para a função de autenticação do projeto hospedada no Supabase, por HTTPS. O servidor verifica a conta; a documentação do backend informa que a senha é armazenada no banco como hash bcrypt. Após autenticação, o servidor emite um token de sessão. O token fica em memória no aplicativo e não é salvo nas preferências locais.

### Preferências e conteúdo local
O aplicativo salva no armazenamento privado do Android preferências de aparência e funcionamento, posições e tamanho da janela, configurações e URIs de imagens escolhidas pelo usuário. O Android pode manter autorização de leitura das imagens para que continuem disponíveis após reiniciar o app.

### Eventos de teclado e mouse
Se ativado, o serviço de acessibilidade recebe eventos de teclas para animar o personagem e operar atalhos do app. O código atual não envia o texto digitado ou esses eventos ao servidor. O serviço retorna false para que as teclas continuem chegando ao aplicativo em primeiro plano.

O acompanhamento global do mouse é opcional e utiliza o Shizuku para identificar e observar dispositivos de entrada. Movimentos e cliques são usados localmente para animar o mascote. Não ative essas permissões se não se sentir confortável com esse acesso.

### Diagnóstico de falhas
O aplicativo pode salvar localmente um trecho do registro de erro fatal para ajudar a identificar falhas. O diagnóstico permanece no armazenamento privado do app e pode ser apagado na tela de diagnóstico ou ao limpar os dados do aplicativo. O código atual não envia automaticamente esse registro ao servidor.

### Aceite dos documentos
O aplicativo registra localmente a data e hora do aceite, as versões dos Termos e da Política, a versão do aplicativo e a versão do Android. Esse registro fica no armazenamento privado do aparelho; não é enviado ao Supabase nesta versão e pode ser perdido se os dados do aplicativo forem apagados ou o app for reinstalado.

## 2. Finalidades
Os dados são utilizados para autenticar participantes da beta, manter preferências, exibir imagens escolhidas, animar o mascote e diagnosticar problemas localmente.

## 3. Compartilhamento e fornecedores
Credenciais e solicitações de autenticação são processadas pela infraestrutura Supabase usada pelo projeto. O app também depende do Android e, opcionalmente, do Shizuku para recursos de sistema. Não foi identificado no código atual SDK de publicidade ou analytics que envie eventos de uso.

## 4. Retenção e controle
Preferências, URIs de imagens, registro de aceite e diagnóstico ficam no armazenamento privado do app até serem alterados, apagados ou removidos com os dados do app. A retenção de contas e sessões beta no servidor depende da configuração do backend.

Você pode revogar permissões de acessibilidade, sobreposição e Shizuku nas configurações do Android. Para apagar dados locais, use as configurações do Android para limpar os dados do Bombi; isso também pode remover imagens e preferências salvas.

## 5. Segurança
O login utiliza HTTPS e o backend emite tokens de sessão. Nenhum sistema é totalmente livre de riscos. Não compartilhe suas credenciais e use uma senha exclusiva para a beta.

## 6. Crianças e adolescentes
Se a legislação exigir autorização de responsável para o uso do aplicativo ou tratamento de dados, obtenha essa autorização antes de continuar. O acesso beta não deve ser usado para coletar dados de outras pessoas.

## 7. Seus direitos e contato
Para solicitar informações, correção ou exclusão de dados relacionados à conta beta, ou esclarecer dúvidas sobre esta política, entre em contato pelo e-mail **suporte.bombicat@gmail.com**. Dados locais podem ser removidos limpando os dados do aplicativo nas configurações do Android.

## 8. Atualizações
Esta política pode mudar quando recursos ou serviços forem alterados. Se a versão mudar, o aplicativo solicitará novo aceite antes do login.
