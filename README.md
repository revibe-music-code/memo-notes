# Memo (HYO) — com.hyo.memo

App Android nativo (Kotlin, Jetpack Compose, Material 3, Room). Sem conta, sem nuvem, 100% offline.

## Gerar o APK
**Android Studio:** File > Open > pasta `Memo` > aguarde o sync > Build > Build APK(s).
**Linha de comando:** `gradle :app:assembleDebug` (Gradle 8.9, JDK 17) -> `app/build/outputs/apk/debug/`.
**GitHub Actions:** suba a pasta para um repositório; o workflow `.github/workflows/build.yml` gera o APK debug como artefato.

## APK de lançamento
Crie `keystore.properties` na raiz (já ignorado pelo git):
```
storeFile=/caminho/memo.jks
storePassword=...
keyAlias=memo
keyPassword=...
```
Depois: `gradle :app:assembleRelease` (ou Build > Generate Signed Bundle para o .aab da Play Store).

## O que existe
- Notas: editor com títulos, negrito/itálico, listas, checklists, links, imagens e anexos; autosave (600 ms + ao sair), histórico de versões, favoritos, pastas.
- Formatação salva como Markdown simples; botão "olho" mostra a visualização (checklists clicáveis).
- Diário por data, com anexos e busca. Pesquisa geral em notas + diário.
- Lembretes com AlarmManager + notificações; reagendados após reiniciar.
- PIN (PBKDF2 + Keystore), biometria, bloqueio automático, bloqueio de capturas.
- Backup criptografado (PBKDF2 210k + AES-256-GCM) e exportação JSON; importar adicionando ou substituindo (com confirmação).
- IA opcional (Gemini/OpenAI), chave cifrada pelo Keystore, envio só após confirmação.

## Limites conhecidos
- O banco Room não é cifrado em repouso (protegido pelo sandbox do Android e pela criptografia do aparelho).
- Imagens aparecem como galeria abaixo do texto (não embutidas no meio do texto).
- Backups carregam anexos em memória: arquivos muito grandes podem falhar.
- Código ainda NÃO foi compilado nem testado em aparelho: rode a checklist da seção 12 do memo.

## v2.0.1 — Publicidade (AdMob) e atualização pelo GitHub

Repositório oficial: `github.com/revibe-music-code/memo-notes` (configurado em `gradle.properties`:
`GITHUB_OWNER`/`GITHUB_REPO`).

**Banners (Google AdMob):** mini banners adaptativos, identificados como "Publicidade", apenas em:
lista de Notas (topo), Diário (topo), Lembretes (fim da lista) e Ajustes (fim).
Nunca na tela Inicial, nunca ao ler/editar notas ou diário, nunca sobre o teclado ou o FAB.
Sem rede/sem preenchimento o banner colapsa e o app segue offline. Nenhum conteúdo de
notas/diário/anexos é enviado à rede de anúncios. Consentimento LGPD/GDPR via UMP antes do SDK.

**Rewarded (exportar backup):** exportação criptografada = 2 anúncios recompensados;
exportação `.json` sem criptografia = 1 anúncio. A recompensa só libera após confirmação
do SDK e vale para uma exportação. Se o anúncio estiver indisponível (offline/sem inventário),
a exportação é liberada sem anúncio para nunca bloquear o backup do usuário.
**Importar/restaurar é sempre gratuito e nunca exige anúncio.**

**IDs do AdMob:** o debug usa sempre os IDs de teste do Google. Para monetizar o release,
crie no AdMob o app e as unidades e preencha em `gradle.properties`:
`ADMOB_APP_ID`, `ADMOB_BANNER_ID_1` (páginas Notas + Diário), `ADMOB_BANNER_ID_2`
(páginas Lembretes + Ajustes) e `ADMOB_REWARDED_ID`, depois recomplile o release.
Enquanto estiverem vazios, o release usa os IDs de teste (roda, mas não gera receita).

**Atualização automática:** Ajustes → "Verificar atualizações" (e verificação silenciosa
no máximo 1x/dia). O app compara a versão do Release mais recente do GitHub, mostra
versão/notas/tamanho, baixa o APK, confere o **SHA-256 publicado no release**, o pacote,
a versão e a **assinatura** contra o app instalado, e só então abre o instalador oficial.
Para publicar uma versão nova: crie o Release no GitHub com o APK assinado (mesma chave)
e um asset `Memo-vX.Y.Z-release.apk.sha256` contendo o hash (formato `sha256sum`).

**Assinatura:** `keystore.properties` + `memo-release.jks` ficam fora do Git (ver `.gitignore`).
Guarde-os com cuidado: sem a mesma chave, o Android não atualiza o app e o atualizador bloqueia
por segurança. Se a v1.0.0 instalada tiver outra assinatura, exporte um backup criptografado,
desinstale a antiga e instale a v2.0.1 — depois restaure o backup normalmente.
