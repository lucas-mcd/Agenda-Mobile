# Cereon Agenda

O Cereon Agenda é um aplicativo Android para organizar compromissos, lembretes e contas.
A agenda funciona offline e guarda os dados no próprio aparelho.

## O que dá para fazer

- Ver os compromissos do dia e os feriados no calendário.
- Agendar tarefas recorrentes, como pagar o cartão todo dia 18.
- Receber um lembrete antes do horário ou ao chegar a um local salvo.
- Fotografar um boleto, copiar a linha digitável e guardar a imagem junto à conta.
- Acompanhar os valores pagos e pendentes do mês na aba **Finanças**.
- Proteger compromissos privados com a biometria ou o PIN do aparelho.

## Como rodar no computador

### 1. Abra o projeto

Baixe o projeto e extraia o ZIP. No Android Studio, clique em **Open**
e selecione a pasta que contém a pasta **app**.

### 2. Prepare o Android Studio

Em **Tools → SDK Manager**, selecione **Android 17 (API 37)** e clique em **Apply**.
Aceite a instalação e aguarde a sincronização do Gradle.
Na primeira vez, conecte o computador à internet para baixar as dependências.

### 3. Inicie o aplicativo

Abra **Tools → Device Manager** e clique em **Create Virtual Device**.
Escolha um modelo de celular, selecione uma imagem do Android e conclua a criação.
Na barra superior, selecione o emulador e clique em **Run ▶**.

A agenda abre com cinco compromissos de exemplo. Para experimentar o controle de pagamentos,
abra **Finanças**, localize a conta de energia e toque em **Marcar como pago**.
