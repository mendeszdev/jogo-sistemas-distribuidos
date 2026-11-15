package br.ucsal.sd.arena.cliente.rede;

import br.ucsal.sd.arena.compartilhado.excecao.AcaoInvalidaException;
import br.ucsal.sd.arena.compartilhado.excecao.CriaturaIndisponivelException;
import br.ucsal.sd.arena.compartilhado.excecao.FaseInvalidaException;
import br.ucsal.sd.arena.compartilhado.excecao.ForaDaRodadaException;
import br.ucsal.sd.arena.compartilhado.excecao.JogadorJaEmPartidaException;
import br.ucsal.sd.arena.compartilhado.excecao.JogoException;
import br.ucsal.sd.arena.compartilhado.excecao.LimiteDeEscolhasException;
import br.ucsal.sd.arena.compartilhado.excecao.NomeEmUsoException;
import br.ucsal.sd.arena.compartilhado.excecao.SessaoInvalidaException;
import br.ucsal.sd.arena.compartilhado.excecao.PartidaInexistenteException;
import java.io.EOFException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.rmi.ConnectException;
import java.rmi.ConnectIOException;
import java.rmi.NoSuchObjectException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.ServerException;
import java.rmi.UnknownHostException;

/**
 * Converte exceções das chamadas remotas em texto para o jogador (sem stack trace nem nome de classe) e diz
 * se a exceção indica que a conexão com o servidor foi perdida. Não depende do JavaFX.
 */
public final class TradutorErros {

    private TradutorErros() {
    }

    /** Texto amigável para mostrar na tela. */
    public static String mensagem(Throwable erro) {
        // Exceções de negócio (card 23)
        if (erro instanceof NomeEmUsoException) {
            return "Esse nome já está em uso. Escolha outro.";
        }
        if (erro instanceof SessaoInvalidaException) {
            return "Sua sessão expirou. Reconecte-se para continuar.";
        }
        if (erro instanceof JogadorJaEmPartidaException) {
            return "Você já está na fila ou em uma partida.";
        }
        if (erro instanceof PartidaInexistenteException) {
            return "Você não está em uma partida. Ela pode ter sido encerrada.";
        }
        if (erro instanceof FaseInvalidaException) {
            return "Essa ação não é permitida nesta fase da partida.";
        }
        if (erro instanceof CriaturaIndisponivelException) {
            return "Essa criatura não está mais disponível.";
        }
        if (erro instanceof LimiteDeEscolhasException) {
            return "Você já escolheu as 3 criaturas.";
        }
        if (erro instanceof ForaDaRodadaException) {
            return "Ação fora de hora: já foi enviada ou o tempo da rodada acabou.";
        }
        if (erro instanceof AcaoInvalidaException) {
            return "Ação inválida. Escolha outra ação.";
        }
        if (erro instanceof JogoException) { // regra de negócio nova que ainda não tem texto próprio
            String texto = erro.getMessage();
            return texto == null || texto.isBlank() ? "O jogo não permitiu essa operação." : texto;
        }
        // Falhas de comunicação
        if (servidorInacessivel(erro)) {
            return "Não foi possível falar com o servidor. Ele pode estar fora do ar, "
                    + "ou o IP e a porta estão incorretos.";
        }
        if (erro instanceof NotBoundException) {
            return "O servidor respondeu, mas o jogo não está disponível nele.";
        }
        if (erro instanceof RemoteException) {
            return "A comunicação com o servidor falhou. Tente novamente.";
        }
        return "Ocorreu um erro inesperado. Tente novamente.";
    }

    /**
     * A exceção significa que esta sessão não é mais utilizável: falha de comunicação do RMI (servidor caiu, rede
     * caiu, tempo esgotado) ou sessão que o servidor já removeu. {@link ServerException} fica de fora porque indica
     * erro de processamento no servidor, com a conexão ainda funcionando.
     */
    public static boolean indicaConexaoPerdida(Throwable erro) {
        if (erro instanceof SessaoInvalidaException) {
            return true;
        }
        return erro instanceof RemoteException && !(erro instanceof ServerException);
    }

    /** Servidor desligado, endereço errado, rede fora ou sem resposta (procura em toda a cadeia de causas). */
    private static boolean servidorInacessivel(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConnectException || t instanceof ConnectIOException || t instanceof UnknownHostException
                    || t instanceof NoSuchObjectException || t instanceof SocketException
                    || t instanceof SocketTimeoutException || t instanceof java.net.UnknownHostException
                    || t instanceof EOFException) {
                return true;
            }
        }
        return false;
    }
}