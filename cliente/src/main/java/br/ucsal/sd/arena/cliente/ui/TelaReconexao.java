package br.ucsal.sd.arena.cliente.ui;

import br.ucsal.sd.arena.cliente.rede.ConexaoServidor;
import br.ucsal.sd.arena.cliente.rede.TradutorErros;
import br.ucsal.sd.arena.compartilhado.excecao.NomeEmUsoException;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * Tela exibida quando a conexão com o servidor é perdida. Oferece "Tentar reconectar" (nova sessão com o mesmo
 * nome, indo para o lobby) e "Voltar ao início". O servidor não guarda a partida de quem some: reconectar
 * começa no lobby.
 */
public final class TelaReconexao {

    private final StackPane raiz = new StackPane();
    private final Label estado = new Label();
    private final Button botaoReconectar = new Button("Tentar reconectar");
    private final Button botaoVoltar = new Button("Voltar ao início");

    private final String host;
    private final int porta;
    private final String ipLocal;
    private final String nome;
    private final Consumer<TelaLobby> aoReconectar;

    public TelaReconexao(String host, int porta, String ipLocal, String nome,
                         Consumer<TelaLobby> aoReconectar, Runnable aoVoltar) {
        this.host = host;
        this.porta = porta;
        this.ipLocal = ipLocal;
        this.nome = nome;
        this.aoReconectar = aoReconectar;

        Label titulo = new Label("Conexão perdida");
        titulo.getStyleClass().add("titulo");
        Label explicacao = new Label("A conexão com o servidor foi perdida. Se você estava em uma partida, "
                + "ela pode ter sido encerrada por W.O.");
        explicacao.getStyleClass().add("secundario");
        explicacao.setWrapText(true);
        Label detalhe = new Label("Servidor: " + host + ":" + porta + " · Jogador: " + nome);
        detalhe.getStyleClass().add("secundario");

        botaoReconectar.getStyleClass().addAll("botao", "botao-primario");
        botaoReconectar.setMaxWidth(Double.MAX_VALUE);
        botaoReconectar.setDefaultButton(true);
        botaoReconectar.setOnAction(e -> reconectar());
        botaoVoltar.getStyleClass().add("botao");
        botaoVoltar.setMaxWidth(Double.MAX_VALUE);
        botaoVoltar.setOnAction(e -> aoVoltar.run());
        estado.getStyleClass().add("secundario");
        estado.setWrapText(true);

        VBox cartao = new VBox(16, titulo, explicacao, detalhe, botaoReconectar, botaoVoltar, estado);
        cartao.getStyleClass().add("cartao");
        cartao.setPadding(new Insets(28));
        cartao.setMaxWidth(420);
        cartao.setMaxHeight(Region.USE_PREF_SIZE);

        raiz.getChildren().add(cartao);
        raiz.setAlignment(Pos.CENTER);
        raiz.getStyleClass().add("raiz");
        Estilo.aplicar(raiz);
    }

    public Parent getRaiz() {
        return raiz;
    }

    private void reconectar() {
        definirOcupado(true);
        mostrar("Reconectando...", false);

        ConexaoServidor conexao = new ConexaoServidor(host, porta, ipLocal);
        TelaLobby lobby = new TelaLobby(nome, host + ":" + porta, conexao); // é o OuvinteEventosJogo
        Thread t = new Thread(() -> {
            try {
                conexao.conectar(nome, lobby);
                Platform.runLater(() -> aoReconectar.accept(lobby));
            } catch (NomeEmUsoException e) {
                // o servidor ainda não removeu a sessão antiga (some sozinha depois do tempo de tolerância)
                Platform.runLater(() -> falhar("Seu nome ainda está registrado no servidor. "
                        + "Aguarde alguns segundos e tente novamente."));
            } catch (Exception e) {
                Platform.runLater(() -> falhar(TradutorErros.mensagem(e)));
            }
        }, "reconectar-servidor");
        t.setDaemon(true);
        t.start();
    }

    private void falhar(String mensagem) {
        definirOcupado(false);
        mostrar(mensagem, true);
    }

    private void mostrar(String mensagem, boolean erro) {
        estado.getStyleClass().remove("erro");
        if (erro) {
            estado.getStyleClass().add("erro");
        }
        estado.setText(mensagem);
    }

    private void definirOcupado(boolean ocupado) {
        botaoReconectar.setDisable(ocupado);
        botaoVoltar.setDisable(ocupado);
    }
}
