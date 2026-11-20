package br.ucsal.sd.arena.servidor;

import br.ucsal.sd.arena.compartilhado.dto.ResultadoPartida;
import br.ucsal.sd.arena.compartilhado.remoto.ClienteCallback;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Card 22: RemoteException no callback remove a sessão (W.O. ao adversário); RuntimeException não. */
class FalhaCallbackTest {

    /** Callback falso: registra partidaEncerrada e, quando {@code falha} está preenchida, lança-a em qualquer método. */
    private static final class CallbackFalso {
        final AtomicReference<Throwable> falha = new AtomicReference<>();
        final List<ResultadoPartida> encerramentos = new CopyOnWriteArrayList<>();
        final ClienteCallback proxy = (ClienteCallback) Proxy.newProxyInstance(
                ClienteCallback.class.getClassLoader(), new Class<?>[]{ClienteCallback.class}, (p, metodo, args) -> {
                    Throwable erro = falha.get();
                    if (erro != null) throw erro;
                    if (metodo.getName().equals("partidaEncerrada")) encerramentos.add((ResultadoPartida) args[0]);
                    return null;
                });
    }

    private final NotificadorCallbacks notificador = new NotificadorCallbacks();
    private ServicoJogoImpl servico;

    @AfterEach
    void limpar() throws Exception {
        if (servico != null) {
            UnicastRemoteObject.unexportObject(servico, true);
        }
        notificador.encerrar();
    }

    private SessaoJogador sessaoDe(String nome) {
        return servico.sessoesAtivas().stream().filter(s -> s.getNome().equals(nome)).findFirst().orElse(null);
    }

    private static void esperar(java.util.function.BooleanSupplier condicao) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condicao.getAsBoolean() && System.nanoTime() < limite) {
            Thread.sleep(10);
        }
    }

    @Test
    void remoteExceptionRemoveSessaoEDaWoAoAdversario() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        CallbackFalso a = new CallbackFalso();
        CallbackFalso b = new CallbackFalso();
        String tokenA = servico.conectar("A", a.proxy);
        String tokenB = servico.conectar("B", b.proxy);
        servico.buscarPartida(tokenA);
        servico.buscarPartida(tokenB);
        SessaoJogador sessaoA = sessaoDe("A");

        a.falha.set(new RemoteException("cliente caiu"));
        notificador.notificar(sessaoA, cb -> cb.jogadoresOnlineAtualizados(List.of()));

        esperar(() -> sessaoDe("A") == null && !b.encerramentos.isEmpty());
        assertEquals(null, sessaoDe("A"), "sessão de A deveria ter sido removida");
        assertEquals(1, b.encerramentos.size(), "B deveria receber partidaEncerrada uma única vez");
        assertTrue(b.encerramentos.get(0).porWO(), "encerramento deveria ser por W.O.");
        assertEquals("B", b.encerramentos.get(0).vencedor());
    }

    @Test
    void runtimeExceptionNaoRemoveSessao() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        CallbackFalso a = new CallbackFalso();
        servico.conectar("A", a.proxy);
        SessaoJogador sessaoA = sessaoDe("A");

        CountDownLatch executou = new CountDownLatch(1);
        notificador.notificar(sessaoA, cb -> {
            executou.countDown();
            throw new IllegalStateException("bug no callback");
        });
        assertTrue(executou.await(5, TimeUnit.SECONDS));
        Thread.sleep(200); // dá tempo de um eventual (indevido) aoFalhar remover a sessão

        assertEquals(sessaoA, sessaoDe("A"), "RuntimeException não deve remover a sessão");
    }

    @Test
    void duasFalhasSimultaneasRemovemUmaUnicaVez() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        CallbackFalso a = new CallbackFalso();
        CallbackFalso b = new CallbackFalso();
        String tokenA = servico.conectar("A", a.proxy);
        String tokenB = servico.conectar("B", b.proxy);
        servico.buscarPartida(tokenA);
        servico.buscarPartida(tokenB);
        SessaoJogador sessaoA = sessaoDe("A");

        // Conta quantas vezes o aoFalhar efetivamente chega ao serviço (todas as falhas, para a mesma sessão).
        AtomicInteger chamadas = new AtomicInteger();
        notificador.setAoFalhar(s -> {
            chamadas.incrementAndGet();
            servico.removerSessao(s, "falha ao notificar o callback");
        });

        a.falha.set(new RemoteException("cliente caiu"));
        // Duas falhas vindas de threads diferentes (a fila serial só ordena; o aoFalhar pode chegar quase junto).
        CountDownLatch largada = new CountDownLatch(1);
        Runnable disparo = () -> {
            try {
                largada.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            servico.removerSessao(sessaoA, "falha simultânea");
        };
        Thread t1 = new Thread(disparo);
        Thread t2 = new Thread(disparo);
        t1.start();
        t2.start();
        for (int i = 0; i < 5; i++) {
            notificador.notificar(sessaoA, cb -> cb.jogadoresOnlineAtualizados(List.of()));
        }
        largada.countDown();
        t1.join(5000);
        t2.join(5000);

        esperar(() -> sessaoDe("A") == null && !b.encerramentos.isEmpty());
        Thread.sleep(200); // qualquer segundo encerramento indevido já teria chegado
        assertEquals(null, sessaoDe("A"));
        assertEquals(1, b.encerramentos.size(), "W.O. deve ser notificado ao adversário uma única vez");
        assertTrue(chamadas.get() <= 5, "notificações pendentes devem ser descartadas após a remoção");
    }
}
