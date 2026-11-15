package br.ucsal.sd.arena.cliente.ui;

import br.ucsal.sd.arena.cliente.rede.TradutorErros;
import br.ucsal.sd.arena.compartilhado.excecao.AcaoInvalidaException;
import br.ucsal.sd.arena.compartilhado.excecao.CriaturaIndisponivelException;
import br.ucsal.sd.arena.compartilhado.excecao.FaseInvalidaException;
import br.ucsal.sd.arena.compartilhado.excecao.ForaDaRodadaException;
import br.ucsal.sd.arena.compartilhado.excecao.JogadorJaEmPartidaException;
import br.ucsal.sd.arena.compartilhado.excecao.JogoException;
import br.ucsal.sd.arena.compartilhado.excecao.LimiteDeEscolhasException;
import br.ucsal.sd.arena.compartilhado.excecao.NomeEmUsoException;
import br.ucsal.sd.arena.compartilhado.excecao.SessaoInvalidaException;
import org.junit.jupiter.api.Test;
import br.ucsal.sd.arena.compartilhado.excecao.PartidaInexistenteException;
import java.net.SocketTimeoutException;
import java.rmi.ConnectException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.ServerException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TradutorErrosTest {

    @Test
    void cadaExcecaoDeNegocioTemMensagemPropria() {
        assertEquals("Esse nome já está em uso. Escolha outro.", TradutorErros.mensagem(new NomeEmUsoException("x")));
        assertEquals("Sua sessão expirou. Reconecte-se para continuar.", TradutorErros.mensagem(new SessaoInvalidaException("x")));
        assertEquals("Você já está na fila ou em uma partida.", TradutorErros.mensagem(new JogadorJaEmPartidaException("x")));
        assertEquals("Você não está em uma partida. Ela pode ter sido encerrada.", TradutorErros.mensagem(new PartidaInexistenteException("x")));
        assertEquals("Essa ação não é permitida nesta fase da partida.", TradutorErros.mensagem(new FaseInvalidaException("x")));
        assertEquals("Essa criatura não está mais disponível.", TradutorErros.mensagem(new CriaturaIndisponivelException("x")));
        assertEquals("Você já escolheu as 3 criaturas.", TradutorErros.mensagem(new LimiteDeEscolhasException("x")));
        assertEquals("Ação fora de hora: já foi enviada ou o tempo da rodada acabou.", TradutorErros.mensagem(new ForaDaRodadaException("x")));
        assertEquals("Ação inválida. Escolha outra ação.", TradutorErros.mensagem(new AcaoInvalidaException("x")));
    }

    @Test
    void excecaoDeNegocioSemTextoProprioUsaAMensagemDoServidor() {
        assertEquals("Regra nova", TradutorErros.mensagem(new JogoException("Regra nova")));
        assertEquals("O jogo não permitiu essa operação.", TradutorErros.mensagem(new JogoException("")));
    }

    @Test
    void servidorForaDoArViraMensagemDeServidorInacessivel() {
        String esperado = "Não foi possível falar com o servidor. Ele pode estar fora do ar, ou o IP e a porta estão incorretos.";
        assertEquals(esperado, TradutorErros.mensagem(new ConnectException("Connection refused", new java.net.ConnectException())));
        // a causa vem dentro de outra exceção: a busca percorre a cadeia inteira
        assertEquals(esperado, TradutorErros.mensagem(new RemoteException("falha", new SocketTimeoutException("Read timed out"))));
    }

    @Test
    void outrasFalhasDeComunicacaoETextoNuncaVazaClasseNemStackTrace() {
        assertEquals("A comunicação com o servidor falhou. Tente novamente.", TradutorErros.mensagem(new RemoteException("x")));
        assertEquals("O servidor respondeu, mas o jogo não está disponível nele.", TradutorErros.mensagem(new NotBoundException("x")));
        assertEquals("Ocorreu um erro inesperado. Tente novamente.", TradutorErros.mensagem(new IllegalStateException("detalhe interno")));
    }

    @Test
    void soSessaoInvalidaEFalhaDeComunicacaoIndicamConexaoPerdida() {
        assertTrue(TradutorErros.indicaConexaoPerdida(new SessaoInvalidaException("x")));
        assertTrue(TradutorErros.indicaConexaoPerdida(new ConnectException("x")));
        assertTrue(TradutorErros.indicaConexaoPerdida(new RemoteException("x")));
        assertFalse(TradutorErros.indicaConexaoPerdida(new ServerException("erro no servidor")));
        assertFalse(TradutorErros.indicaConexaoPerdida(new PartidaInexistenteException("x")));
        assertFalse(TradutorErros.indicaConexaoPerdida(new FaseInvalidaException("x")));
        assertFalse(TradutorErros.indicaConexaoPerdida(new CriaturaIndisponivelException("x")));
        assertFalse(TradutorErros.indicaConexaoPerdida(new IllegalStateException("x")));
    }
}