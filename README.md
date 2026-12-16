# Winterhold

[Baixar APK Android](https://raw.githubusercontent.com/ThHSzR/winterhold/main/dist/winterhold-demo-debug.apk) · [Código Android](android/) · [Firmware](backend/) · [Web](web/)

O Winterhold monitora temperatura e umidade por sala e opera portas e aparelhos de ar-condicionado. Uma placa ESP8266/NodeMCU v2 coleta os sinais e recebe comandos por MQTT. O aplicativo Android reúne o receptor MQTT, a persistência, as regras de operação, os alertas e o servidor web. O navegador acessa o mesmo estado da central.

Documentação da versão Android **0.9.2**, código **12**. A branch `main` reúne a versão integrada. O APK direto é atualizado pelo workflow Android após a compilação e os testes; a identificação do último binário publicado fica em [dist/README.md](dist/README.md).

[Manual técnico em PDF · Rev. B](docs/Documentacao_Oficial_Winterhold.pdf) · [Word da edição anterior](docs/Documentacao_Oficial_Winterhold.docx)

[Pranchas EL–01 a EL–05](docs/Pranchas.pdf) · [Tabela de furos](docs/Ligacoes.csv) · [Simulador lógico offline](docs/Simulador.html) (baixe e abra no navegador)

[Esquema elétrico A3](docs/Esquema_Winterhold.pdf) · [Imagem em alta resolução](docs/Esquema_Winterhold.png)

Para a primeira montagem, siga as páginas 2–10 do manual. Use USB para a placa, fonte externa de 5 V para periféricos e GND comum. Confira a tensão da bobina antes de ligar. A carga de prova é um LED de baixa tensão.

![Esquema de bancada](docs/Esquema_Winterhold.png)

## Sumário

1. [Escopo e arquitetura](#1-escopo-e-arquitetura)
2. [Componentes e pinagem](#2-componentes-e-pinagem)
3. [Instalação e primeiro uso](#3-instalação-e-primeiro-uso)
4. [Contas e permissões](#4-contas-e-permissões)
5. [Ambientes e telemetria](#5-ambientes-e-telemetria)
6. [Ar-condicionado, agenda e presença](#6-ar-condicionado-agenda-e-presença)
7. [Portas e registro de acesso](#7-portas-e-registro-de-acesso)
8. [Alertas e canais](#8-alertas-e-canais)
9. [Demonstração e testes físicos](#9-demonstração-e-testes-físicos)
10. [Rede e contrato MQTT](#10-rede-e-contrato-mqtt)
11. [API web](#11-api-web)
12. [Persistência e ciclo de vida](#12-persistência-e-ciclo-de-vida)
13. [Compilação e testes](#13-compilação-e-testes)
14. [Diagnóstico](#14-diagnóstico)
15. [Comissionamento e manutenção](#15-comissionamento-e-manutenção)
16. [Arquivos e referências](#16-arquivos-e-referências)

## 1 Escopo e arquitetura

A central de automação executa no celular Android e reúne aquisição, regras e operação das salas. O processamento local dispensa um computador ou broker externo durante o uso. O Node/Baileys integrado ao APK ARM64 mantém a conexão de WhatsApp; o aplicativo Termux não é necessário.

| Componente | Responsabilidade |
| --- | --- |
| ESP8266 | Sensores, presença, recepção/emissão IR e saída do relé. |
| Android | MQTT, regras, agendas, histórico, contas locais, alertas e serviço em primeiro plano. |
| Web | Consulta e ações autorizadas pelo perfil; não mantém uma central separada. |
| Node/Baileys | Pareamento e submissão de mensagens WhatsApp. |
| Serviços externos | Operadora SMS, SMTP e rede WhatsApp, quando configurados. |

A fonte de verdade é o estado privado do Android. A web consulta a API aproximadamente a cada cinco segundos. Seleção da sala e modo de operação são compartilhados, portanto um cliente pode mudar o foco dos demais. Abrir uma página não deve disparar comandos físicos.

## 2 Componentes e pinagem

O firmware atual utiliza `ESP8266WiFi.h` e o ambiente PlatformIO `nodemcuv2`. A placa de referência é a NodeMCU v2. O menu **MQTT** contém os parâmetros de conexão dos dispositivos; o firmware fornecido é para ESP8266.

| Componente | Ligação definida em `backend/include/config.h` | Função |
| --- | --- | --- |
| DHT22 | GPIO 4 / D2 | Temperatura e umidade. |
| HC-SR501 | GPIO 12 / D6 | Presença por movimento. |
| Receptor IR | GPIO 14 / D5 | Decodificação de controles remotos. |
| Relé | GPIO 13 / D7 | Saída digital HIGH/LOW. |
| Emissor IR | GPIO 5 / D1 | Comandos no protocolo de ar configurado para o ambiente. |

A montagem deve respeitar a alimentação e a faixa de entrada da placa utilizada. Use driver/transistor no emissor IR e no acionamento quando necessário. O GPIO não deve ser ligado diretamente à rede elétrica. A proteção e o isolamento da montagem elétrica precisam de verificação em bancada; o software não atesta segurança elétrica.

### Aquisição e publicação

O DHT22 fornece temperatura e umidade a cada dois segundos. A placa publica a cada segundo, portanto duas mensagens consecutivas podem trazer a mesma amostra. Um valor indisponível aparece como `null`; não o interprete como zero. Confira o horário de chegada antes de concluir que uma leitura está congelada.

O PIR informa movimento na conexão, nas mudanças e na publicação periódica. Uma pessoa parada pode deixar de gerar movimento. O sinal serve à regra de climatização e não indica quantas pessoas estão na sala.

## 3 Instalação e primeiro uso

1. Obtenha a branch `main` e compile conforme a seção 13 ou use o [APK Android publicado](https://raw.githubusercontent.com/ThHSzR/winterhold/main/dist/winterhold-demo-debug.apk).
2. Instale em Android API 26 ou superior. O pacote com runtime WhatsApp integrado é ARM64; outras arquiteturas exigem build compatível.
3. Abra o Winterhold e permita notificações, SMS e execução sem restrição de bateria conforme os recursos utilizados.
4. Entre com uma das contas iniciais da seção 4. O modo real inicia ativo e a simulação fica pausada após reinício.
5. Como admin, configure um usuário staff com telefone WhatsApp em formato internacional, por exemplo `+5511999999999`.
6. Copie a chave MQTT e identifique o IP do Android em Ajustes.
7. Preencha localmente as credenciais do firmware, grave a NodeMCU e conecte-a à rede da central.
8. Cadastre a sala em Ambientes, escolha o tipo de porta e o staff responsável. Configure as faixas e os favoritos.
9. No navegador, acesse `https://IP_DO_CELULAR:8792/`, confira a impressão SHA-256 do certificado mostrada no APK e entre com a conta desejada.
10. Teste os canais e os atuadores na bancada antes de usar agendas automáticas.

Uma atualização com assinatura compatível preserva os dados privados. Desinstalar ou limpar dados remove histórico, configurações e sessão WhatsApp. Faça o planejamento de migração antes de substituir uma instalação assinada com outra chave.

### Configuração de uma placa por sala

Em `backend/include/config.h`, preencha os parâmetros abaixo antes de compilar. Para instalar uma segunda placa, repita o procedimento com outro identificador. Duas placas com a mesma identidade tornam ambígua a origem dos dados.

| Parâmetro | Como preencher |
| --- | --- |
| WIFI_SSID e WIFI_PASSWORD | Rede acessível à placa e com rota para a central. |
| MQTT_HOST | Vazio para descoberta automática por mDNS. Host ou IP opcional como alternativa. |
| MQTT_PORT e MQTT_USER | 1883 e winterhold. Não use a conta de acesso ao painel. |
| MQTT_PASSWORD | Chave MQTT exibida pelo aplicativo. Mantenha a cópia local fora dos commits. |
| DEVICE_ID | Identificador estável, por exemplo sala-01. Use o mesmo valor no cadastro e nos tópicos. |

Abra o monitor serial a 115200 baud. Verifique primeiro a associação Wi-Fi e depois a sessão MQTT. O firmware tenta restabelecer Wi-Fi em intervalos de 10 segundos e MQTT em intervalos de 5 segundos. Se o painel web abrir e a placa permanecer ausente, confira a porta 1883 e a chave: a página usa outra conexão.

## 4 Contas e permissões

A central Android gerencia as contas e verifica o perfil antes de liberar as operações. A conta admin é fixa; as demais contas iniciais são criadas uma vez. O cadastro de usuários fica em JSON nas preferências privadas do aplicativo.

| Login / senha inicial | Perfil | Uso |
| --- | --- | --- |
| `admin` / `admin` | admin | Acesso total; gerenciamento de usuários no APK. |
| `aluno` / `aluno` | student | Início, seleção da sala e controle de ar/temperatura. |
| `professor` / `professor` | professor | Início, Ambientes, ar, agenda e operação de portas. |
| `staff` / `staff` | staff | Início, Ambientes, ar, portas e consulta de logs. |

O aluno não recebe ferramentas de administração ou dados de porta. O professor não registra fechamento de porta elétrica; essa ação pertence a staff/admin. O staff não gerencia agendas. O admin mantém o acesso às agendas e aos diagnósticos. A API também verifica as permissões; ocultar botões não é a única restrição.

A conta staff inicial não possui telefone cadastrado. O admin deve cadastrar seu WhatsApp antes de atribuí-lo como responsável por uma sala. Criar outro staff também exige telefone. Apenas admin administra os usuários, e essa tela fica no aplicativo Android.

Login gera uma sessão em memória. Alterar, desativar ou excluir um usuário revoga suas sessões; reiniciar o processo exige novo login. O cookie web usa HttpOnly, SameSite=Strict e Secure no HTTPS, com Max-Age de oito horas no navegador.

## 5 Ambientes e telemetria

Cada ponto real tem `DEVICE_ID` estável de 1 a 40 caracteres (`A–Z`, `a–z`, números, `_` e `-`), nome, ícone, favorito e mínimo/máximo de temperatura e umidade. O cadastro admite até 32 dispositivos reais; o receptor mantém até oito conexões MQTT simultâneas.

Um ID novo com amostra válida pode aparecer automaticamente. Para completar a operação de portas, o admin deve configurar tipo de porta e responsável. O ponto `sala-01` é reservado para testes e não pode ser excluído. Remover outro ambiente apaga sua configuração, suas amostras e suas agendas; telemetria posterior do mesmo ID pode cadastrá-lo novamente.

A central usa a hora de recebimento do Android. O `timestamp` do ESP é informativo; não substitui esse relógio. Uma mensagem com as duas medidas nulas é rejeitada. Os intervalos aceitos são −40 a 85 °C e 0 a 100%; aceitar um número não comprova calibração.

Início destaca favoritos e a sala selecionada. Histórico mantém a janela de amostras; Alertas reúne os eventos. Cada dispositivo guarda até 60 leituras. Ausência de amostra por mais de 15 segundos gera perda de comunicação na próxima verificação, executada a cada cinco segundos.

## 6 Ar-condicionado, agenda e presença

### Comando manual

Alunos, professores, staff e admin podem ligar/desligar e definir temperatura de **17 a 30 °C**. O protocolo configurado para cada ambiente é usado pelo mesmo caminho de envio dos botões, agendas e desligamento por ausência. A interface bloqueia IR no modo demo. Ambientes ainda não configurados preservam o envio COOLIX legado de 24 bits, sem repetição extra.

Para configurar, entre como admin em **Testes → Sinal do controle de ar → Configurar protocolo do ar**:

1. **Com o controle original:** toque em **Aprender com controle original** e pressione um botão apontando para o receptor em até 30 segundos. Um comando completo reconhecido grava a captura e configura o protocolo suportado. Quando o firmware decodifica o estado comum do ar, também preserva modelo, temperatura, modo e ventilação para gerar os comandos seguintes. **Usar protocolo recebido** faz a mesma configuração a partir da captura já exibida.
2. **Sem o controle original:** abra **Buscar protocolo sem o controle**, passe por **Anterior/Próximo** e use **Testar: ligar a 25 °C**. Ajuste o modelo do controle se necessário. Quando o ESP confirmar a emissão e o ar responder, toque em **O ar respondeu — usar este protocolo**. A busca só altera a configuração em uso após essa confirmação.

Não é criado outro controle remoto: ligar/desligar, temperatura, agendas e desligamento automático passam a sintetizar os comandos no protocolo salvo. A configuração e a captura ficam persistidas no celular, separadamente por dispositivo, inclusive após reiniciar o app. Trocar de candidato na busca não emite sinais automaticamente.

A lista de busca vem de `IRac::isProtocolSupported()` do firmware instalado. O aprendizado identifica protocolos implementados pela biblioteca; uma captura `UNKNOWN`, truncada ou composta apenas por repetição não fornece um conjunto novo de comandos. Protocolos somente decodificáveis podem ser inspecionados/repetidos, mas não são apresentados como controle completo de ar. As funções e os limites efetivos dependem do protocolo/modelo do aparelho. Atualize tanto o APK quanto o firmware para este fluxo.

Comandos configurados usam o formato comum `kind: "ac"` em `winterhold/<id>/ir/enviar`; o firmware gera os bytes via `IRac`. A confirmação `ir/enviado` inclui o `request_id` e informa emissão ou rejeição pelo firmware; a central encerra a espera após 10 segundos sem confirmação. Isso não comprova recepção pelo ar. Repetições curtas não substituem a última captura completa e o receptor é suspenso durante a transmissão para evitar aprender o próprio sinal.

O estado apresentado é o comando solicitado, mantido separadamente por ID de ambiente. Não há retorno físico de potência ou temperatura configurada do ar-condicionado. Um envio MQTT bem-sucedido não comprova que o aparelho recebeu o sinal IR. O modelo de ar precisa ser compatível e o emissor deve ter posicionamento adequado.

Exemplo de comando gerado depois de configurar GREE (dados ilustrativos):

```json
{"kind":"ac","request_id":"pedido-1","protocol":"GREE","model":1,"power":true,"temperature":23,"mode":1,"fan":0,"swing":false,"swingHorizontal":false,"turbo":false,"quiet":false}
```

`mode` usa o enum comum IRac: 0 automático, 1 frio, 2 quente, 3 desumidificar e 4 ventilação. `fan` usa 0 automático, 1 mínimo, 2 baixo, 3 médio, 4 alto, 5 máximo e 6 médio-alto. A interface existente continua oferecendo suas operações habituais; os demais campos preservam a configuração decodificada.

### Agenda semanal

Professores e admin configuram início, fim e dias de segunda a sábado. A agenda se repete semanalmente até ser removida; domingo e intervalos que atravessam a meia-noite são rejeitados. Na mesma sala, faixas sobrepostas em dias comuns são recusadas; intervalos adjacentes são aceitos. Há limite de 100 agendas.

A execução usa o relógio/fuso do Android e ciclos de cinco segundos. A central e o MQTT precisam estar ativos. Ao entrar em um intervalo, envia ligar; ao sair, envia desligar. Editar/remover agendas não deve deixar um comando associado a uma sala que deixou de estar agendada. A temperatura solicitada é mantida por sala durante a execução da central; a agenda usa o último ajuste daquela sala, ou 25 °C se ainda não houve ajuste. O reinício dentro de um intervalo pode reenviar ligar. Não existe comprovação de execução física ou fila garantida de recuperação de comandos perdidos.

### Janela de presença

O HC-SR501 inicia uma observação de cinco minutos junto ao intervalo. Novas observações começam a cada vinte minutos. Sem movimento na janela, a central envia desligar uma vez e mantém o bloqueio daquela ocorrência até o próximo intervalo. Um intervalo adjacente inicia nova observação.

Para iniciar uma janela com presença já detectada, a amostra HIGH precisa ter no máximo 15 segundos. O firmware também republica presença junto à telemetria, inclusive sem mudança de nível. Eventos verdadeiros recebidos durante a janela contam como movimento. Falta de comunicação não comprova ausência física; confirme funcionamento e cobertura do sensor na bancada.

### Exemplo de segunda-feira, das 08:00 às 09:00

Com a sala em modo real, selecione segunda-feira e salve o intervalo. Confira a hora no Android. A tabela descreve a execução esperada quando há movimento em todas as janelas.

| Horário local | Verificação |
| --- | --- |
| 08:00 a 08:05 | Comando de ligar no início da agenda e primeira observação. |
| 08:20 a 08:25 | Segunda observação. Movimento às 08:10 não cobre esta janela. |
| 08:40 a 08:45 | Última observação antes do fim do intervalo. |
| 09:00 | Fim da agenda. Confira o desligamento no aparelho. |

Se a segunda janela passar sem movimento, o desligamento ocorre ao terminar essa observação. Voltar à sala às 08:30 não reinicia automaticamente a mesma ocorrência. Os instantes dependem do ciclo de verificação.

## 7 Portas e registro de acesso

| Tipo | Abertura | Fechamento | Evidência disponível |
| --- | --- | --- | --- |
| Elétrica | Publica HIGH; após aproximadamente um segundo, publica LOW no relé. | Staff/admin registra o fechamento presencial sem comandar relé. | Publicação MQTT e nível informado pelo ESP. |
| Não elétrica | Envia solicitação WhatsApp ao staff responsável. | Envia solicitação WhatsApp ao mesmo responsável. | Resultado da submissão da mensagem. |

O professor pode solicitar abertura de ambos os tipos. A tentativa de registrar fechamento elétrico por professor é negada e registrada. Cada sala mantém estado estimado de aberta/fechada, data e log com usuário, perfil, ação, meio, resultado e detalhe. São preservados os 500 registros mais recentes; staff e admin consultam logs de todas as salas.

O estado é inferido: não existe sensor de posição de porta. Para porta não elétrica, a submissão de uma mensagem não comprova que o responsável executou a ação. Para porta elétrica, HIGH/LOW não comprova que a fechadura ou a carga respondeu. Pulsos simultâneos na mesma porta são rejeitados durante o pulso em andamento. Se a central/rede falhar entre HIGH e LOW, o pulso pode não terminar; não há temporizador autônomo no firmware para esse caminho. Esse cenário exige teste controlado antes do uso físico.

## 8 Alertas e canais

As regras comparam temperatura e umidade com os limites da sala. Uma nova violação gera evento por ambiente, variável e lado da faixa. Leituras sucessivas na mesma condição não repetem o envio; a normalização permite nova ocorrência. Reconhecer o evento na tela não elimina a condição física.

Os destinatários em Equipe são diferentes dos usuários de login/staff. Cada contato tem telefone, e-mail, variáveis, canais e habilitação. O envio combina contato ativo, variável e interseção dos canais do contato com os canais globais.

| Canal | Configuração |
| --- | --- |
| Notificação Android | Permissão de notificação quando exigida pelo sistema. |
| SMS | SIM com serviço, permissão SEND_SMS e destino internacional. Pode gerar custo. |
| E-mail | Host SMTP, usuário, remetente e senha; SSL/TLS implícito na porta 465, AUTH LOGIN. |
| WhatsApp | Runtime ARM64 integrado ou ponte externa HTTPS, token e conta pareada pelo QR. |

SMTP não oferece porta configurável, STARTTLS na 587, OAuth ou anexos. Para Titan, use os parâmetros da conta, normalmente `smtp.titan.email`; para cPanel, use o hostname real da hospedagem. O login costuma ser o endereço completo. A conexão 465 sai do Android; não é necessário criar encaminhamento dessa porta no roteador. `535` indica recusa de autenticação. Consulte a documentação do provedor para acesso externo e senha de aplicativo, se aplicável.

Baileys é uma integração não oficial. A ponte integrada escuta somente `127.0.0.1:8791`; a web recebe estado/QR pelo Android. Sessão e reservas ficam em diretório privado, preservado nas atualizações compatíveis. Novo pareamento substitui a sessão anterior.

As tentativas são reservadas antes da chamada externa. `queued` significa processamento; `submitted`, submissão aceita; `blocked`, configuração/permissão ausente; `failed` ou `uncertain`, falha ou conclusão não comprovada. Não há reenvio automático garantido nem confirmação final unificada. Confira recebimento no destino.

### Ativação dos canais

1. Em Equipe, escolha o contato de teste. Confira se está ativo, se recebe a variável do ensaio e se o endereço ou telefone corresponde ao destinatário.
2. Habilite o canal no contato e na configuração global. Para descobrir onde está uma falha, valide um canal por vez.
3. Para e-mail, preencha host, usuário, remetente e senha em Ajustes. Salve e faça um teste. Se houver recusa de autenticação, verifique se a conta permite clientes externos. Se houver timeout, teste a conectividade da rede do celular com o servidor SMTP.
4. Para SMS, confira a permissão no Android e o serviço da operadora. Para a notificação local, verifique também se as notificações do aplicativo estão habilitadas no sistema.
5. Para WhatsApp, abra Ajustes → WhatsApp. No telefone da conta remetente, abra Aparelhos conectados e leia o QR exibido pela central. Aguarde `connected`. Use Novo pareamento somente para trocar ou recuperar a sessão.
6. Confira o evento, o resultado por canal e a mensagem recebida. Registre horário e sala. Se a tentativa for incerta, confira o destino antes de repetir.

### Ponte WhatsApp

O APK ARM64 inclui Node 24.18.0 e Baileys 7.0.2. A central supervisiona o processo e mantém os módulos em `files/bridge-runtime`. Na instalação integrada, o aplicativo gera o token. Para usar a ponte externa, informe a URL base HTTPS sem o caminho /send e configure o mesmo token nos dois lados.

A ponte exige `Authorization: Bearer TOKEN_DA_PONTE`. Essas rotas pertencem à ponte, separada da API web da seção 11.

| Rota | Uso | Interpretação |
| --- | --- | --- |
| GET /status | Consultar conexão e QR disponível. | O QR permite vincular a conta. Não o inclua em registros de suporte. |
| POST /relink | Solicitar novo pareamento. | 202 pairing_requested indica solicitação aceita. Aguarde a conexão. |
| POST /send | Enviar id, to e message. | 202 submitted indica submissão. already_reserved identifica uma tentativa já reservada. |

Use telefone internacional em E.164 e texto de 1 a 1500 caracteres. O ID deve ter entre 1 e 180 caracteres, usando letras, números, sublinhado, dois-pontos ou hífen. O corpo aceita até 8192 caracteres. A ponte envia texto individual. Em caso de erro, confira campos (400), token (401) ou conexão e tentativa anterior (503). Consulte o [guia da ponte](backend/whatsapp/README.md) para instalação externa.

## 9 Demonstração e testes físicos

O modo real inicia ativo. Como admin, ative Demonstração e confirme que eventos fictícios podem enviar mensagens reais. Cinco ambientes possuem leituras, limites e histórico independentes: Sala de aula 01, Laboratório 02, Sala de servidores, Administração e Auditório.

### Faixas iniciais da simulação

| Ambiente | ID | Temperatura (°C) | Umidade (%) |
| --- | --- | --- | --- |
| Sala de aula 01 | demo_sala01 | 19 a 26 | 35 a 65 |
| Laboratório 02 | demo_lab02 | 20 a 24 | 40 a 60 |
| Sala de servidores | demo_servidores | 17 a 22 | 30 a 55 |
| Administração | demo_adm | 21 a 28 | 35 a 70 |
| Auditório | demo_auditorio | 18 a 25 | 30 a 68 |

### Ensaio de alerta no Laboratório 02

A simulação no APK pode enviar mensagens reais. Antes de iniciar, confira os destinatários e canais habilitados. Use a faixa inicial do laboratório e mantenha a umidade em 50% para isolar a temperatura.

| Etapa | Leitura | Resultado esperado |
| --- | --- | --- |
| 1. Estabelecer referência | 22 °C | Dentro da faixa. |
| 2. Superar o máximo | 25 °C | Nova ocorrência por temperatura alta. |
| 3. Manter a condição | 26 °C | Sem novo envio pela mesma violação. |
| 4. Normalizar | 23 °C | A regra volta a admitir outra ocorrência. |
| 5. Repetir | 25 °C | Novo evento. Compare os horários das etapas 2 e 5. |

Para verificar alertas, pause a atualização automática, escolha a sala e defina uma leitura normal, uma fora da faixa, outra ainda na mesma condição e uma normalizada. Verifique eventos e entregas a cada transição. Mensagens automáticas levam `[SIMULADO]`; testes explícitos levam `[TESTE SIMULADO]`. A prévia web independente não envia mensagens e não representa hardware.

A tela Testes, exclusiva de admin, exibe sensores, presença com horário, IR recebido e relé. A alternância manual do relé exige modo real, seleção do dispositivo, MQTT ativo, telemetria e estado recentes e ausência de comando pendente. A confirmação é o nível informado pelo ESP, não uma medida elétrica da carga. IR e relé não devem ser operados em cargas reais sem preparação da bancada.

## 10 Rede e contrato MQTT

| Porta TCP | Serviço |
| --- | --- |
| 8792 | HTTPS normal da web/API. |
| 8790 | HTTP; login/API somente por loopback, por exemplo com ADB. |
| 1883 | MQTT 3.1.1, TCP sem TLS, usuário `winterhold` e chave do APK. |
| 8791 | Ponte Baileys privada em loopback. |
| 8787 | Prévia web independente no computador. |
| 465 | SMTP de saída para o provedor. |

Se usar endereço fixo, reserve um IP para o Android no DHCP ou atualize `MQTT_HOST` quando o endereço mudar. O APK não configura roteadores, VPN ou domínio. HTTP da LAN é rejeitado para a API; use HTTPS e confira o certificado local. MQTT precisa de uma rede protegida.

| Tópico | Direção | Conteúdo |
| --- | --- | --- |
| `winterhold/<id>/leituras` | ESP → central | JSON de medidas, timestamp e relé. |
| `winterhold/<id>/presenca` | ESP → central | JSON com `device_id` e `presence` booleano. |
| `winterhold/<id>/ir/recebido` | ESP → central | Protocolo, bits, repetição, overflow, value/state e estado comum `ac` quando decodificável. |
| `winterhold/<id>/ir/protocolos` | ESP → central | Lista de protocolos IRac compilados, em blocos de até 8; `reset` inicia a lista ao conectar. |
| `winterhold/<id>/ir/enviado` | ESP → central | Confirmação de emissão/rejeição com `device_id`, `request_id`, `ok` e erro opcional. |
| `winterhold/<id>/rele/estado` | ESP → central | `HIGH` ou `LOW`. |
| `winterhold/<id>/rele/set` | Central → ESP | `HIGH` ou `LOW`. |
| `winterhold/<id>/ir/enviar` | Central → ESP | Comando IR JSON. |

```json
{"device_id":"sala-01","timestamp":null,"temperatura_c":24.5,"umidade_pct":50.0,"rele":"LOW"}
```

```json
{"protocol":"COOLIX","bits":24,"value":"0xB25F50","repeat":0}
```

O segundo exemplo ilustra o formato, sem afirmar compatibilidade física com um aparelho específico. O receptor implementa CONNECT, PUBLISH QoS 0, SUBSCRIBE/SUBACK, PINGREQ/PINGRESP e desconexão, incluindo encaminhamento para assinantes. Não oferece todas as garantias de um broker geral. O limite de pacote é 2048 bytes na central; o buffer MQTT do firmware é 512 bytes. Não há fila de telemetria perdida no ESP.

## 11 API web

| Método / rota | Finalidade |
| --- | --- |
| GET `/healthz` | Saúde do servidor, sem comprovar sensores ou canais. |
| POST `/api/v1/login` | Valida usuário/senha e gera cookie de sessão. |
| POST `/api/v1/logout` | Encerra a sessão do navegador. |
| GET `/api/v1/state` | Estado filtrado pelo perfil autenticado. |
| POST `/api/v1/action` | Ações sobre a central. |
| GET `/api/v1/bridge` | Estado/QR WhatsApp, admin. |
| POST `/api/v1/bridge` | Novo pareamento, admin. |

POST exige `X-Winterhold-Request: 1` e origem compatível. Credenciais SMTP e token da ponte não voltam no snapshot. Usuários e senhas não são expostos pelo endpoint de estado. Os estados HTTP mais usados são 200, 400 para ação/parâmetros inválidos, 401 para sessão ausente e 403 para acesso HTTP remoto ou ponte sem permissão.

O corpo das ações é JSON com `type`. Resumo do contrato:

| Ação | Campos principais / condição |
| --- | --- |
| `selectedDevice` | `value`: ID existente; seleção compartilhada. |
| `setAcPower` | `id`, `power`: booleano; perfil com controle de ar e modo real. |
| `setAcTemperature` | `id`, `temperature`: 17–30; mesmas condições do ar. |
| `openDoor`, `closeDoor` | `id`: sala selecionada; regras de perfil e tipo de porta. |
| `saveAcSchedule` | `id`, `scheduleId`, `days`: 1–6, `start`, `end`: HH:mm. |
| `removeAcSchedule` | `scheduleId`; professor/admin. |
| `saveEnvironment` | `environment` com ID, nome, ícone, limits, doorType e guardStaffId; admin. |
| `removeEnvironment` | `id`; admin, ponto de testes protegido. |
| `favoriteEnvironment` | `id`, `value`: booleano; admin. |
| `mode` | `value`: esp/demo; ativar demo requer acknowledgeRealDelivery=true; admin. |
| `running`, `offline` | `value`: booleano; admin em demo. |
| `setDemoReading` | `id`, `temperature`, `humidity`; admin em demo. |
| `simulateAlert`, `testAlert` | `metric`: temperature/humidity; admin. |
| `resolveAlert` | `id` de evento; admin. |
| `toggleRelay` | `id`; admin e condições de teste físico válidas. |
| `addContact` | `name`, `role`; admin. |
| `contactActive` | `id`, `value`; admin. |
| `contactDestination` | `id`, `phone`, `email`; admin. |
| `contactItem` | `id`, `group`: metrics/channels, `value`; alternância, admin. |
| `channel` | `channel`, `value`; habilitação global, admin. |
| `deliverySettings` | smtpHost, smtpUser, smtpFrom, bridgeUrl e segredos opcionais; admin. |
| `limit` | `key`, `value`; compatibilidade legada em demo, admin. |

`deliverySettings` não é um PATCH genérico: envie os campos públicos a preservar; segredos vazios mantêm os atuais. `contactItem` alterna o item; repetir a requisição desfaz a primeira alteração. Não repita comandos físicos após timeout sem conferir o estado.

### Exemplos de requisição

Envie cada corpo separadamente para `POST /api/v1/action`, com sessão válida, cabeçalho de requisição e `Content-Type: application/json`. Consulte `GET /api/v1/state` após cada alteração. A seleção abaixo afeta a central compartilhada.

```json
{"type":"selectedDevice","value":"sala-01"}
```

Para ajustar o ar de uma sala real, confirme antes o dispositivo selecionado. Verifique o resultado no visor do equipamento.

```json
{"type":"setAcTemperature","id":"sala-01","temperature":23}
```

Para reproduzir a etapa 2 do ensaio da seção 9, use uma sessão admin com demonstração ativa e atualização pausada.

```json
{"type":"setDemoReading","id":"demo_lab02","temperature":25,"humidity":50}
```

Em caso de erro, valide a sessão, o perfil, o modo e o ID antes de repetir. Se uma requisição de porta ou ar perder a resposta, confira o estado físico antes de reenviar o comando.

## 12 Persistência e ciclo de vida

O estado de ambientes, leituras, eventos, agendas e logs é serializado em JSON no armazenamento privado. As contas usam a chave `users_json` nas preferências `web_access_prototype`. Os segredos SMTP e da ponte utilizam Android Keystore. O diretório `files/whatsapp-session` guarda autenticação e reservas do Baileys.

O serviço em primeiro plano mantém a central quando a atividade é fechada. O projeto solicita condições de bateria e usa retomada após boot/desbloqueio. Parada forçada pelo sistema de aplicativos exige reabertura; rede, energia e políticas do fabricante podem interromper o serviço. Não há garantia de operação ininterrupta.

A simulação retorna pausada e o modo real ativo na restauração. Agendas persistem, mas o acompanhamento de execução é em memória. O estado do ar e da porta continua estimado; reinício não constitui confirmação física dos atuadores.

## 13 Compilação e testes

### Web

Requer Node.js 20 ou superior. A prévia usa JavaScript sem etapa de bundling:

```sh
cd web
npm test
npm start
```

Abra `http://127.0.0.1:8787/`. Para rede local, use `HOST=0.0.0.0 PORT=8787 npm start`. A prévia não substitui MQTT/API Android nem valida a comunicação física.

### Android

O projeto declara JDK 17, Gradle 8.13, Android Gradle Plugin 8.13.2, Kotlin 2.2.21, SDK de compilação 36, target 35 e mínimo 26. Abra a pasta `android/` no Android Studio. A primeira sincronização precisa de internet e dos componentes SDK.

Para incluir o WhatsApp ARM64, prepare antes o runtime na raiz:

```sh
cd backend/whatsapp
npm ci --omit=optional --ignore-scripts
cd ../..
python -m pip install lief==0.17.6
python android/prepare-runtime.py
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon
```

Saídas: `android/app/build/outputs/apk/debug/app-debug.apk` e APK de instrumentação em `android/app/build/outputs/apk/androidTest/debug/`. Um build sem preparação do runtime não contém a ponte ARM64 completa. A assinatura debug do repositório é apenas de desenvolvimento.

Em emulador descartável, execute `bash android/test-local-central.sh`. Esse roteiro instala, testa persistência/serviço e reinicia o emulador. Não execute o ciclo de vida em um telefone com dados a preservar. Os testes de mensagens usam receptor local e não comprovam recebimento SMS/SMTP/WhatsApp externo.

### Firmware

Com PlatformIO, edite `backend/include/config.h` localmente com Wi-Fi, host opcional, chave MQTT e ID único. Não publique as credenciais. Depois:

```sh
pio run -d backend
pio run -d backend -t upload
pio device monitor -d backend
```

A porta está definida como `/dev/ttyUSB*`; adapte-a ao computador. Dependências: DHT sensor library, Adafruit Unified Sensor, PubSubClient, IRremoteESP8266 e ArduinoJson 6. São necessárias conexão com os repositórios de pacotes e uma placa compatível para gravação.

### Integração contínua

Os workflows Android e Web verificam pushes em `main`, `ESP` e `APK`. O Android compila APK/testes e executa emuladores API 30 e 35. O workflow do firmware também compila a NodeMCU v2. Só o job da `main` publica automaticamente o APK em `dist`. O APK versionado também fornece as bibliotecas e os certificados verificados usados como alternativa na preparação do runtime; ele deve ser preservado.

Os guias de cada componente apontam para este README como referência funcional. Os manuais em PDF e Word reproduzem essas instruções.

## 14 Diagnóstico

| Sintoma | Verificação |
| --- | --- |
| Página não abre | Serviço ativo, IP, mesma rede, isolamento Wi-Fi e HTTPS 8792. |
| API retorna 403 no HTTP da LAN | Use HTTPS; HTTP autenticado é exclusivo do loopback. |
| Login não entra | Use as contas locais da seção 4; reinicie a sessão após mudanças de usuário. |
| Staff não aparece no cadastro | Deve estar ativo, ter perfil staff e telefone WhatsApp válido. |
| Agenda recusada | Dias 1–6, fim posterior ao início e ausência de sobreposição na mesma sala. |
| Ar não reage | Modo real, MQTT, inscrição do ESP, protocolo/modelo configurados em Testes, firmware atualizado, driver e posicionamento IR. |
| Porta sem confirmação | Confira nível do relé e horário, sem inferir posição física da porta. |
| SMTP 535 | Usuário completo, senha, acesso externo e senha de aplicativo do provedor. |
| submitted sem recebimento | Verifique destino/provedor; submissão não é entrega final. |
| Build para antes de compilar | Confira Gradle, SDK 36, JDK, rede e acesso aos repositórios. |

Com depuração autorizada, para diagnóstico da API:

```sh
adb forward tcp:18790 tcp:8790
curl http://127.0.0.1:18790/healthz
curl -c cookies.txt -H 'X-Winterhold-Request: 1' -H 'Content-Type: application/json' \
  --data '{"username":"admin","password":"admin"}' http://127.0.0.1:18790/api/v1/login
curl -b cookies.txt http://127.0.0.1:18790/api/v1/state
```

Não publique o snapshot completo: admin recebe contatos e chave MQTT. O navegador pode mostrar aviso do certificado local; compare sua impressão com o APK antes de confiar.

## 15 Comissionamento e manutenção

### Checklist de entrada em operação

| Etapa | Procedimento | Critério de aceitação |
| --- | --- | --- |
| Identificação | Conferir placa, firmware, DEVICE_ID e sala cadastrada. | Cada dispositivo corresponde ao ambiente correto. |
| Rede | Iniciar central e conectar ESP à rede configurada. | Telemetria chega ao ID esperado e mantém horário recente. |
| Sensores | Comparar temperatura/umidade com referência. | Valores coerentes com a referência da bancada. |
| Presença | Gerar movimento e observar nível e horário na tela Testes. | O sinal acompanha o sensor e as janelas de observação. |
| Infravermelho | Testar ligar, desligar e ajustar temperatura no equipamento. | O ar compatível responde aos três comandos. |
| Porta elétrica | Testar abertura com carga de ensaio e observar HIGH/LOW. | Pulso termina e a saída retorna a LOW. |
| Porta com staff | Solicitar abertura/fechamento e acompanhar o responsável. | Mensagem chega ao destino e o log identifica usuário e operação. |
| Alertas | Aplicar condição normal, violação e normalização. | Eventos e canais seguem as regras e os filtros do destinatário. |
| Agenda | Testar um intervalo e a janela sem movimento. | Liga no intervalo e envia desligar conforme a agenda ou ausência. |
| Recuperação | Reiniciar a central e reconectar a rede. | Cadastro e agendas permanecem; conexão e modo de operação são conferidos. |

Registre dispositivo, versão do APK/firmware, data, configuração utilizada, resultado e evidência de cada ensaio. Um teste automatizado de API não substitui a verificação da resposta física do equipamento.

### Atualização e manutenção

1. Identifique as versões instaladas e preserve as configurações da instalação.
2. Atualize o APK com assinatura compatível; não limpe os dados durante uma atualização comum.
3. Atualize o firmware do ponto correto, mantendo seu DEVICE_ID e os parâmetros da central.
4. Confira o IP do Android, a conexão MQTT e o estado do pareamento WhatsApp.
5. Revise permissões do sistema, configuração de bateria e a hora/fuso do Android.
6. Execute os ensaios correspondentes aos componentes alterados.
7. Consulte o histórico de eventos e os logs de acesso para acompanhar falhas ou operações pendentes.

Não há fila de recuperação no firmware para amostras perdidas durante uma desconexão. Estados de porta e ar são estimados a partir dos comandos; sua conferência física faz parte da operação. Use a tela Testes para inspecionar o sinal do relé, o IR recebido e os horários antes de repetir um comando.

## 16 Arquivos e referências

| Caminho | Conteúdo |
| --- | --- |
| `android/app/src/main/java/.../DemoCentral.kt` | API, integração MQTT, portas e execução das agendas. |
| `DemoStore.kt` | Estado, limites, agendas, validação e serialização. |
| `AcPresenceGuard.kt` | Janelas de observação de presença. |
| `MqttIngress.kt`, `EspTelemetry.kt` | Broker reduzido e contrato de amostras. |
| `WebAccessUsers.kt` | Contas locais, perfis e sessões. |
| `WinterholdUi.kt` | Interface Compose por perfil. |
| `AlertDelivery.kt`, `EmbeddedBridge.kt` | Canais e processo Node integrado. |
| `backend/src/main.cpp`, `backend/include/config.h` | Firmware e parâmetros da placa. |
| `backend/whatsapp/` | Ponte e dependências Node/Baileys. |
| `web/app.js`, `web/demo.js`, `web/server.mjs` | Interface e prévia independente. |
| `android/app/src/test`, `android/app/src/androidTest`, `web/test` | Testes automatizados. |

Referências técnicas: [MQTT 3.1.1, OASIS](https://docs.oasis-open.org/mqtt/mqtt/v3.1.1/os/mqtt-v3.1.1-os.html), [Android: serviços em primeiro plano](https://developer.android.com/develop/background-work/services/foreground-services), [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266) e [PlatformIO: NodeMCU v2](https://docs.platformio.org/en/latest/boards/espressif8266/nodemcuv2.html).
