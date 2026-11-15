package br.ucsal.sd.arena.compartilhado.excecao;

import java.io.Serial;

/** O jogador não está em nenhuma partida: ainda não foi pareado ou a partida já terminou (ex.: W.O.). */
public class PartidaInexistenteException extends JogoException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PartidaInexistenteException(String mensagem) {
        super(mensagem);
    }
}