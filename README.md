# VORTEX Gravador (versão de teste)

[Baixar o APK](https://github.com/clebesvaudissonmine-create/vortex-grava-o/releases/latest/download/vortex-gravador.apk)

App de teste, separado do VORTEX. Grava a tela, o áudio do jogo (quando o app permite) e o microfone, salva clipes dos últimos 30 a 120 segundos, tem botão flutuante ajustável e histórico.

O app avisa quando há versão nova. Todas as versões são assinadas com a mesma chave de teste, guardada no cache do GitHub Actions. O GitHub apaga o cache depois de 7 dias sem compilação; para uma chave permanente, cadastre os segredos `KEYSTORE_BASE64` e `KEYSTORE_PASSWORD` (nunca os coloque em arquivos do repositório).

Áudio "Auto": grava o som do jogo e, enquanto o app não entrega áudio, o microfone (use o alto-falante, sem fone).

`docs/` tem a especificação e o protótipo de telas.
