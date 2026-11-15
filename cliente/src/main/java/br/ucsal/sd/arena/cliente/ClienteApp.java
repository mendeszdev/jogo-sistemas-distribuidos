package br.ucsal.sd.arena.cliente;

import br.ucsal.sd.arena.cliente.rede.ConexaoServidor;
import br.ucsal.sd.arena.cliente.rede.ConfiguracaoRmiCliente;
import br.ucsal.sd.arena.cliente.ui.TelaConexao;
import br.ucsal.sd.arena.cliente.ui.TelaReconexao;
import br.ucsal.sd.arena.cliente.ui.TelaLobby;
import br.ucsal.sd.arena.cliente.ui.TelaDraft;
import br.ucsal.sd.arena.cliente.ui.TelaBatalha;
import br.ucsal.sd.arena.compartilhado.dto.Criatura;
import java.util.List;
import br.ucsal.sd.arena.compartilhado.dto.EstadoBatalha;
import br.ucsal.sd.arena.compartilhado.dto.PartidaInfo;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.application.Application;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class ClienteApp extends Application {

    private Scene cena;
    private TelaLobby lobbyAtual;
    private TelaDraft draftAtual;
    private TelaBatalha batalhaAtual;
    private List<Criatura> catalogo = List.of();

    @Override
    public void start(Stage stage) {
        cena = new Scene(new TelaConexao(this::mostrarLobby).getRaiz(), 960, 600);
        stage.setTitle("Arena de Elementais");
        stage.setScene(cena);
        stage.show();
    }

    private void mostrarConexao() {
        encerrarDraft();
        encerrarBatalha();
        lobbyAtual = null;
        trocarTela(new TelaConexao(this::mostrarLobby).getRaiz());
    }

    private void mostrarLobby(TelaLobby lobby) {
        lobbyAtual = lobby;
        lobby.getConexao().setAoPerderConexao(() -> Platform.runLater(() -> mostrarReconexao(lobby)));
        lobby.setAoSair(this::mostrarConexao);
        lobby.setAoPartidaEncontrada(this::mostrarDraft);
        lobby.setAoDraftAtualizado(estado -> {
            catalogo = estado.pool();
            if (draftAtual != null) draftAtual.atualizar(estado);
        });
        lobby.setAoBatalhaIniciada(this::mostrarBatalha);
        lobby.setAoRodadaResolvida(resultado -> {
            if (batalhaAtual != null) batalhaAtual.rodadaResolvida(resultado);
        });
        lobby.setAoPartidaEncerrada(resultado -> {
            encerrarDraft();
            encerrarBatalha();
            mostrarMensagem("Partida encerrada", "Vencedor: " + resultado.vencedor()
                    + (resultado.porWO() ? " (W.O.)" : ""));
        });
        trocarTela(lobby.getRaiz());
    }

    /** Conexão perdida (heartbeat ou chamada remota): oferece reconectar ou voltar ao início. */
    private void mostrarReconexao(TelaLobby lobby) {
        if (lobbyAtual != lobby) {
            return; // aviso atrasado de uma conexão que já foi descartada
        }
        ConexaoServidor antiga = lobby.getConexao();
        encerrarDraft();
        encerrarBatalha();
        lobbyAtual = null;
        // Libera o que ficou da sessão antiga sem travar a interface (pode demorar se o servidor não responde).
        Thread limpeza = new Thread(antiga::desconectar, "limpar-conexao-antiga");
        limpeza.setDaemon(true);
        limpeza.start();
        TelaReconexao tela = new TelaReconexao(antiga.getHost(), antiga.getPorta(), antiga.getIpLocal(),
                lobby.getNome(), this::mostrarLobby, this::mostrarConexao);
        trocarTela(tela.getRaiz());
    }

    private void mostrarDraft(PartidaInfo info) {
        encerrarDraft();
        encerrarBatalha();
        draftAtual = new TelaDraft(lobbyAtual.getConexao(), info.nomeAdversario());
        trocarTela(draftAtual.getRaiz());
    }

    /** Abre a batalha com o catálogo recebido durante o draft. */
    private void mostrarBatalha(EstadoBatalha estado) {
        encerrarDraft();
        encerrarBatalha();
        batalhaAtual = new TelaBatalha(lobbyAtual.getConexao(), catalogo);
        batalhaAtual.atualizar(estado);
        trocarTela(batalhaAtual.getRaiz());
    }

    private void mostrarMensagem(String titulo, String texto) {
        Label cabecalho = new Label(titulo);
        cabecalho.getStyleClass().add("titulo");
        VBox raiz = new VBox(16, cabecalho, new Label(texto));
        raiz.setPadding(new Insets(24));
        raiz.getStyleClass().add("raiz");
        raiz.getStylesheets().add(ClienteApp.class.getResource("/br/ucsal/sd/arena/cliente/arena.css").toExternalForm());
        trocarTela(raiz);
    }

    private void encerrarDraft() {
        if (draftAtual != null) {
            draftAtual.encerrar();
            draftAtual = null;
        }
    }

    private void encerrarBatalha() {
        if (batalhaAtual != null) {
            batalhaAtual.encerrar();
            batalhaAtual = null;
        }
    }

    private void trocarTela(Parent raiz) {
        cena.setRoot(raiz);
    }

    @Override
    public void stop() {
        encerrarDraft();
        encerrarBatalha();
        if (lobbyAtual != null) {
            lobbyAtual.getConexao().desconectar(); // libera o nome e o callback ao fechar a janela
        }
    }

    public static void main(String[] args) {
        ConfiguracaoRmiCliente.aplicar(); // timeouts do RMI: antes de qualquer uso do RMI
        launch(args);
    }
}
