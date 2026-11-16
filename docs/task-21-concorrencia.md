# Estratégia de concorrência (card 21)

Base da seção 4 do relatório. Descreve onde estão os locks, quais estruturas são thread-safe,
como o deadlock é evitado e o resultado da revisão dos cards 12, 14, 15, 19 e 20.

## 1. Modelo de threads do servidor

| Thread / pool | Origem | O que executa |
| --- | --- | --- |
| Threads RMI (pool do runtime) | uma por chamada remota | `conectar`, `buscarPartida`, `escolherCriatura`, `enviarAcao`, `heartbeat`... |
| `notificador-callback-N` | `NotificadorCallbacks` (cached pool, daemon) | envio dos callbacks aos clientes (rede, lento) |
| `timer-draft` | `Partida.TIMERS` (1 thread, compartilhada por todas as salas) | `fecharDraftPorTimeout` |
| `timer-turno-<sala>` | `TimerTurno` (1 thread por sala) | `RodadaSimultanea.fecharPorTimeout` |
| `heartbeat-monitor` | `HeartbeatMonitor` (1 thread) | varre sessões e remove quem expirou |

Regra central: **nenhuma thread segura um lock enquanto faz I/O de rede.** Os callbacks só são
*enfileirados* dentro dos locks; o envio real acontece nas threads `notificador-callback-N`.

## 2. Locks e o que cada um protege

| Lock | Classe | Protege |
| --- | --- | --- |
| `lobbyLock` (`ReentrantLock`) | `ServicoJogoImpl` | fila de matchmaking, pareamento, status de lobby, montagem/enfileiramento da lista de jogadores online, remoção de sessão |
| `lock` (monitor) | `Partida` | pool, escolhas A/B, fase, época, prazos, motor de batalha, rodada corrente, transições de fase |
| `lock` (monitor) | `RodadaSimultanea` | mapa de ações, flag `fechada`, timer e prazo da rodada |

Granularidade: **um lock por sala** (`Partida`) e **um lock por rodada**. Salas diferentes não
disputam lock entre si, então duas partidas em paralelo não se bloqueiam. O único lock global é o
`lobbyLock`, usado só em operações curtas (nenhuma espera de rede dentro dele).

Não há lock por criatura: o pool é por sala e toda decisão de escolha (existe? já foi escolhida?
limite de 3?) acontece de forma atômica dentro do monitor da sala. É isso que garante que, em uma
disputa pela mesma criatura, só uma chamada vence.

## 3. Coleções e estados compartilhados

| Estrutura | Tipo | Por que é segura |
| --- | --- | --- |
| `sessoes` (token → sessão) | `ConcurrentHashMap` | acesso concorrente das threads RMI, do monitor de heartbeat e do lobby |
| `tokenPorNome` (nome → token) | `ConcurrentHashMap` | `putIfAbsent` atômico garante unicidade do nome sem lock |
| `fila` (matchmaking) | `ArrayDeque` | **não** é thread-safe; só é tocada com `lobbyLock` |
| `pool`, `escolhasA`, `escolhasB`, `motor`, `rodada` | `ArrayList`/`LinkedHashSet`/objetos | só são tocados com o `lock` da `Partida` |
| `acoes`, `fechada`, `timer` da rodada | `LinkedHashMap`/`boolean`/`ScheduledFuture` | só com o `lock` da `RodadaSimultanea` |
| `SessaoJogador.status` | `AtomicReference` | troca por `compareAndSet`, sem lock |
| `SessaoJogador.partida`, `ultimoHeartbeat`, `Partida.fase` | `volatile` | visibilidade entre threads (a escrita de `fase` ocorre sob o lock da sala) |
| fila de notificações por jogador | `FilaSerial` (`ConcurrentLinkedQueue` + `AtomicBoolean`) | sem lock; garante ordem de entrega por jogador |

Snapshots enviados por callback são imutáveis: `EstadoDraft` copia as coleções no construtor
(`List.copyOf`, `Set.copyOf`), então a thread de notificação nunca lê coleção que o servidor
ainda altera.

## 4. Ordem de aquisição de locks (prevenção de deadlock)

Hierarquia única, sempre nesta ordem:

```
lobbyLock  ->  Partida.lock  ->  RodadaSimultanea.lock
```

Nunca se adquire um lock "de cima" estando com um "de baixo". Pontos que aplicam a regra:

- `buscarPartida` -> `parear` -> `Partida.iniciar()`: `lobbyLock` depois `Partida.lock`. OK.
- `removerSessao` -> `Partida.encerrarPorWO()` -> `RodadaSimultanea.cancelar()`: `lobbyLock`,
  `Partida.lock`, `RodadaSimultanea.lock`. OK.
- `Partida.enviarAcao`: valida dentro do `Partida.lock`, **solta** o lock e só então chama
  `rodada.registrarAcao` (que pode resolver a rodada).
- `RodadaSimultanea`: decide quem fecha a rodada dentro do seu lock, **sai do lock** e só então
  chama o resolvedor, que entra em `Partida.lock`. Assim a rodada nunca segura o próprio lock
  esperando o da sala.
- `Partida.resolverRodada`: ao terminar a partida, chama `aoEncerrar` (que entra no `lobbyLock`)
  **depois** de sair do monitor da sala. Entrar no lobby segurando a sala inverteria a ordem
  e poderia travar contra `removerSessao`.
- Notificações: dentro de qualquer lock só há `notificar(...)`, que enfileira e retorna.
  Um cliente lento ou morto não segura lock nenhum.

## 5. Mecanismos de consistência por cenário

**Disputa pela mesma criatura no draft.** `escolherCriatura` verifica pool, repetição e limite
dentro do monitor da sala; o primeiro a entrar leva, os demais recebem
`CriaturaIndisponivelException`. Evidência: `DraftEstresseTest` (card 29), 32 threads x 1.000
iterações por cenário, com zero duplicações e nenhum time acima de 3.

**Barreira da rodada.** A transição `fechada: false -> true` ocorre sob o lock da rodada; apenas a
thread que a faz resolve a rodada. Ação x timeout e duas ações simultâneas resolvem exatamente uma
vez. Evidência: `RodadaSimultaneaTest` (1.000 repetições ação x timeout).

**Timer x ação.** O timeout chegando depois do fechamento por ações vê `fechada == true` e sai sem
efeito. Na sala, timer de draft usa uma "época" (`epoca`): timer antigo, cancelado ou posterior a
W.O./fim do draft não altera o estado.

**Desconexão durante a partida.** `encerrarPorWO` é idempotente (só a primeira chamada encerra),
cancela timers e rodada, e `resolverRodada` ignora resolução tardia (`fase != BATALHA`).

**Ordem das notificações.** `FilaSerial` por jogador mantém a ordem de envio; o enfileiramento
sob lock da sala/lobby preserva a ordem lógica dos eventos.

## 6. Revisão dos cards 12, 14, 15, 19 e 20

| Card | Resultado |
| --- | --- |
| 12 · Conexão e saída | Unicidade de nome por `putIfAbsent`; remoção por caminho único e idempotente (`removerSessao` com `sessoes.remove(token, sessao)`). Sem problemas. |
| 14 · Lobby e matchmaking | Fila, pareamento e status sob `lobbyLock`; status por CAS. `parear` tem ramo defensivo que devolve jogadores à frente da fila. Sem problemas. |
| 15 · Draft ao vivo | Toda a lógica de escolha sob o lock da sala; snapshots imutáveis; timeout por época. Sem problemas. |
| 19 · Barreira da rodada | Decisão de fechamento atômica; resolução fora do lock. Sem problemas. |
| 20 · Timer de turno | Uma thread de timer por sala, encerrada com a sala (`close`). Resolução tardia descartada pela checagem de fase/número da rodada. Sem problemas. |

## 7. Limitações e pontos de atenção (para a defesa)

- O timer do draft é **uma única thread para todas as salas** (`Partida.TIMERS`). O trabalho feito
  nela é curto (só enfileira notificações), mas com muitas salas simultâneas os timeouts de draft
  são atendidos em série.
- `HeartbeatMonitor` compara `Instant` (relógio de parede). Um ajuste do relógio do sistema pode
  expirar ou prolongar sessões; `System.nanoTime()` seria mais robusto.
- Callback que lança `RemoteException` apenas gera log; a sessão cai pelo heartbeat. Só
  `RuntimeException` derruba a sessão imediatamente.
- A garantia vem do código e dos testes de carga; os testes não provam a ausência de todo
  entrelaçamento possível.

## 8. Problemas encontrados na revisão (corrigidos em 15/11)

O merge dos cards 23 e 28 reverteu partes já integradas em `ServicoJogoImpl` e deixou o cliente sem
compilar. Corrigido:

- `enviarAcao` voltou a delegar para `Partida.enviarAcao` (estava lançando
  `UnsupportedOperationException("TODO card 19")`, o que impedia a batalha pela rede).
- `liberarPartida` e o callback `aoEncerrar` foram restaurados: sem eles, jogadores ficavam
  `EM_PARTIDA` para sempre depois de uma vitória ou W.O.
- Mensagens e `PartidaInexistenteException` do card 23 aplicadas em `ServicoJogoImpl` (nome em uso,
  sessão inválida, já em fila/partida, jogador sem partida).
- `TelaLobby` tinha `getNome()` duplicado e não compilava.
