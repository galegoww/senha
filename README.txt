COFRE - app Android de senhas (Kotlin + Jetpack Compose)

COMO GERAR O APK
1. Instale o Android Studio (https://developer.android.com/studio).
2. File > Open > escolha a pasta "Cofre". Aguarde o Gradle sincronizar.
3. Build > Build Bundle(s) / APK(s) > Build APK(s).
4. O arquivo fica em app/build/outputs/apk/debug/app-debug.apk.
5. Passe o APK para o celular e instale (permita "fontes desconhecidas").
   Ou conecte o celular por USB (depuração USB ligada) e clique em Run.

SEGURANCA
- Senha mestra -> PBKDF2-HMAC-SHA256 (250 mil iteracoes) -> chave AES-256-GCM.
- Cofre salvo criptografado em arquivo privado do app (sem backup na nuvem).
- Bloqueia capturas de tela, bloqueia apos 1 min em segundo plano,
  e limpa a area de transferencia apos 30 s.
- Sem permissao de internet.
