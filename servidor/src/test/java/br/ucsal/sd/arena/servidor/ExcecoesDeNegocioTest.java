package br.ucsal.sd.arena.servidor;

import br.ucsal.sd.arena.compartilhado.dto.Acao;
import br.ucsal.sd.arena.compartilhado.dto.ResultadoRodada;
import br.ucsal.sd.arena.compartilhado.dto.TipoAcao;
import br.ucsal.sd.arena.compartilhado.excecao.CriaturaIndisponivelException;
import br.ucsal.sd.arena.compartilhado.excecao.FaseInvalidaException;
import br.ucsal.sd.arena.compartilhado.excecao.ForaDaRodadaException;
import br.ucsal.sd.arena.compartilhado.excecao.JogadorJaEmPartidaException;
import br.ucsal.sd.arena.compartilhado.excecao.LimiteDeEscolhasException;
import br.ucsal.sd.arena.compartilhado.excecao.NomeEmUsoException;
import br.ucsal.sd.arena.compartilhado.excecao.PartidaInexistenteException;
import br.ucsal.sd.arena.compartilhado.excecao.SessaoInvalidaException;
import br.ucsal.sd.arena.compartilhado.remoto.ClienteCallback;
import br.ucsal.sd.arena.servidor.batalha.RodadaSimultanea;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.rmi.server.UnicastRemoteObject;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Cada exceção de negócio do servidor, com a mensagem que o jogador pode ver. */
class ExcecoesDeNegocioTest {

    private final NotificadorCallbacks notificador = new NotificadorCallbacks();
    private ServicoJogoImpl servico;

    private static ClienteCallback callbackNulo() {
        return (ClienteCallback) Proxy.newProxyInstance(ClienteCallback.class.getClassLoader(),
                new Class<?>[]{ClienteCallback.class}, (proxy, metodo, args) -> null);
    }

    @AfterEach
    void limpar() throws Exception {
        if (servico != null) {
            UnicastRemoteObject.unexportObject(servico, true);
        }
        notificador.encerrar();
    }

    /** Conecta A e B e os pareia (o draft começa). Devolve {tokenA, tokenB}. */
    private String[] parearDoisJogadores() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        String a = servico.conectar("A", callbackNulo());
        String b = servico.conectar("B", callbackNulo());
        servico.buscarPartida(a);
        servico.buscarPartida(b);
        return new String[]{a, b};
    }

    @Test
    void nomeEmUso() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        servico.conectar("Ana", callbackNulo());
        NomeEmUsoException e = assertThrows(NomeEmUsoException.class, () -> servico.conectar("ana", callbackNulo()));
        assertEquals("O nome \"ana\" já está em uso. Escolha outro.", e.getMessage());
    }

    @Test
    void sessaoInvalida() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        SessaoInvalidaException e = assertThrows(SessaoInvalidaException.class, () -> servico.escolherCriatura("x", 1));
        assertEquals("Sua sessão é inválida ou expirou. Conecte-se novamente.", e.getMessage());
    }

    @Test
    void jogadorJaEmFilaOuPartida() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        String a = servico.conectar("A", callbackNulo());
        servico.buscarPartida(a);
        JogadorJaEmPartidaException e = assertThrows(JogadorJaEmPartidaException.class, () -> servico.buscarPartida(a));
        assertEquals("Você já está na fila ou em uma partida.", e.getMessage());
    }

    @Test
    void salaInexistente() throws Exception {
        servico = new ServicoJogoImpl(notificador);
        String a = servico.conectar("A", callbackNulo());
        PartidaInexistenteException e = assertThrows(PartidaInexistenteException.class, () -> servico.escolherCriatura(a, 1));
        assertEquals("Você não está em uma partida. Ela pode ter sido encerrada.", e.getMessage());
    }

    @Test
    void criaturaIndisponivelPorJaTerSidoEscolhidaOuNaoExistir() throws Exception {
        String[] t = parearDoisJogadores();
        servico.escolherCriatura(t[0], 1);
        CriaturaIndisponivelException jaEscolhida = assertThrows(CriaturaIndisponivelException.class, () -> servico.escolherCriatura(t[1], 1));
        assertEquals("Essa criatura já foi escolhida por um dos jogadores.", jaEscolhida.getMessage());
        CriaturaIndisponivelException inexistente = assertThrows(CriaturaIndisponivelException.class, () -> servico.escolherCriatura(t[1], 99));
        assertEquals("Essa criatura não existe no pool desta partida.", inexistente.getMessage());
    }

    @Test
    void limiteDeTresEscolhas() throws Exception {
        String[] t = parearDoisJogadores();
        for (int id = 1; id <= 3; id++) servico.escolherCriatura(t[0], id);
        LimiteDeEscolhasException e = assertThrows(LimiteDeEscolhasException.class, () -> servico.escolherCriatura(t[0], 4));
        assertEquals("Você já escolheu as 3 criaturas.", e.getMessage());
    }

    @Test
    void faseInvalidaDepoisDoFimDoDraft() throws Exception {
        String[] t = parearDoisJogadores();
        for (int id = 1; id <= 3; id++) servico.escolherCriatura(t[0], id);
        for (int id = 4; id <= 6; id++) servico.escolherCriatura(t[1], id);
        FaseInvalidaException e = assertThrows(FaseInvalidaException.class, () -> servico.escolherCriatura(t[0], 7));
        assertEquals("O draft não está ativo nesta partida.", e.getMessage());
    }

    @Test
    void foraDaRodada() throws Exception {
        Acao acao = new Acao(TipoAcao.ATACAR, 0);
        RodadaSimultanea rodada = new RodadaSimultanea(3, "A", "B",
                (numero, acoes) -> {
                    Map<String, ResultadoRodada> r = new HashMap<>();
                    acoes.keySet().forEach(k -> r.put(k, new ResultadoRodada(numero, List.of("ev"), null)));
                    return r;
                }, token -> acao, r -> { });
        rodada.registrarAcao("A", acao);
        assertEquals("Você já enviou sua ação nesta rodada.",
                assertThrows(ForaDaRodadaException.class, () -> rodada.registrarAcao("A", acao)).getMessage());
        assertEquals("Você não participa da rodada 3.",
                assertThrows(ForaDaRodadaException.class, () -> rodada.registrarAcao("X", acao)).getMessage());
        rodada.registrarAcao("B", acao); // fecha a rodada
        assertEquals("O tempo da rodada 3 acabou.",
                assertThrows(ForaDaRodadaException.class, () -> rodada.registrarAcao("B", acao)).getMessage());
    }
}