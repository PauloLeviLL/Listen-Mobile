# Listen-Mobile — Instruções dos agentes

## 1. Identidade do projeto

Listen-Mobile é o aplicativo Android nativo do Listen.

- Linguagem: Kotlin.
- Interface: Jetpack Compose.
- Design system: Material 3 personalizado.
- Reprodução: AndroidX Media3 / ExoPlayer.
- Arquitetura atual: reprodução local com MediaSessionService.
- Namespace: com.paulolevill.listen.mobile.

O aplicativo deve manter a identidade visual do Listen Desktop, adaptada à experiência Android.

## 2. Regras obrigatórias

- Trabalhe somente no escopo solicitado.
- Não faça refatorações amplas sem autorização.
- Não altere arquivos que não sejam necessários para a tarefa.
- Antes de editar, leia os arquivos envolvidos e entenda suas dependências.
- Preserve comportamentos existentes.
- Não invente funcionalidades ou dados para preencher telas.
- Não adicione dependências sem apresentar justificativa e pedir autorização.
- Não altere configurações do Gradle sem necessidade comprovada.
- Não modifique o Listen Desktop ou Listen API.
- Não faça alterações especulativas.

## 3. Arquitetura e funcionalidades

- Preserve a separação entre interface, reprodução e serviços.
- PlaybackService é responsável pela sessão de reprodução.
- PlaybackController gerencia a comunicação entre interface e serviço.
- Não mova a lógica de reprodução para componentes visuais.
- Não substitua MediaSessionService sem uma justificativa arquitetural.
- Não implemente integração com API, streaming, YouTube, autenticação ou catálogo sem solicitação explícita.
- A interface deve estar preparada para receber dados reais futuramente.
- Não utilize músicas, álbuns ou capas fictícias como dados permanentes.

## 4. Interface e identidade visual

- Siga a identidade visual do Listen.
- Utilize a paleta monocromática escura já estabelecida.
- Preserve o fundo animado AmbientBackground.
- Não introduza glassmorphism.
- Não substitua o design por componentes Material 3 padrão sem personalização.
- Evite emojis como ícones da interface.
- Preserve proporções, espaçamentos e hierarquia visual.
- Considere diferentes tamanhos de tela.
- Respeite as barras de sistema nativas do Android.
- Prefira componentes reutilizáveis e simples.

## 5. Kotlin e Compose

- Mantenha os pacotes e convenções existentes.
- Evite imports duplicados ou não utilizados.
- Utilize Modifier de forma consistente.
- Não introduza estados duplicados.
- Preserve os parâmetros públicos dos componentes sempre que possível.
- Evite abstrações desnecessárias.
- Não remova código funcional apenas para simplificar uma implementação.

## 6. Processo de desenvolvimento

Para cada tarefa:

1. Analise os arquivos envolvidos.
2. Identifique o menor conjunto de alterações necessário.
3. Explique brevemente o plano antes de implementar.
4. Implemente somente o escopo aprovado.
5. Execute a compilação.
6. Informe os arquivos modificados e o resultado da verificação.

Se encontrar um problema fora do escopo, informe antes de corrigi-lo.

## 7. Build e verificação

Comando principal:

.\gradlew.bat assembleDebug

Execute a compilação depois das alterações.

Não considere uma tarefa concluída se a compilação falhar.

Não altere testes para esconder problemas de implementação.

## 8. Git e segurança

- Nunca execute git commit.
- Nunca execute git push.
- Nunca execute git reset --hard.
- Nunca execute git clean.
- Nunca descarte alterações do usuário.
- Não altere branches sem autorização.
- Não sobrescreva arquivos sem verificar seu conteúdo atual.
- Antes de concluir, informe o resultado de git status e git diff.
- O usuário é responsável por aprovar commits e pushes.

## 9. Comunicação

- Responda em português brasileiro.
- Explique decisões técnicas de forma objetiva.
- Não esconda limitações ou erros.
- Não afirme que algo foi testado se não foi.
- Não implemente funcionalidades além do pedido.