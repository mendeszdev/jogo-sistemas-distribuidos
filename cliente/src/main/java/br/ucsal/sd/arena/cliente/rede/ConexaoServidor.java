package br.ucsal.sd.arena.cliente.rede;

import br.ucsal.sd.arena.compartilhado.excecao.JogoException;
import br.ucsal.sd.arena.compartilhado.excecao.NomeEmUsoException;
import br.ucsal.sd.arena.compartilhado.remoto.ServicoJogo;
import br.ucsal.sd.arena.compartilhado.excecao.SessaoInvalidaException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Encapsula a conexão do cliente: lookup, exportação do callback, token e heartbeat. */
public class ConexaoServidor {

    /** Intervalo entre heartbeats, em segundos. */
    public static final int INTERVALO_HEARTBEAT_SEGUNDOS = 5;

    /** Heartbeats seguidos com falha de comunicação até considerar a conexão perdida. */
    public static final int LIMITE_FALHAS_HEARTBEAT = 2;

    private static final Logger LOG = Logger.getLogger(ConexaoServidor.class.getName());

    private final String host;
    private final int porta;
    private final String ipLocal;

    private ServicoJogo servico;
    private ClienteCallbackImpl callback;
    private volatile ScheduledExecutorService heartbeat;
    private volatile String token;
    private final AtomicInteger falhasSeguidasHeartbeat = new AtomicInteger();
    private final AtomicBoolean conexaoPerdida = new AtomicBoolean();
    private volatile Runnable aoPerderConexao = () -> { };

    /**
     * @param ipLocal IP do cliente alcançável pelo servidor; se nulo/vazio, o RMI escolhe sozinho
     *                (suficiente apenas quando servidor e cliente estão na mesma máquina).
     */
    public ConexaoServidor(String host, int porta, String ipLocal) {
        this.host = host;
        this.porta = porta;
        this.ipLocal = ipLocal;
    }

    public synchronized void conectar(String nome, OuvinteEventosJogo ouvinte)
            throws RemoteException, NotBoundException, NomeEmUsoException {
        if (token != null) {
            throw new IllegalStateException("Já conectado");
        }
        conexaoPerdida.set(false);
        falhasSeguidasHeartbeat.set(0);
        // Precisa vir ANTES de exportar o callback: o stub embute este endereço para o servidor chamar de volta.
        if (ipLocal != null && !ipLocal.isBlank()) {
            System.setProperty("java.rmi.server.hostname", ipLocal.strip());
        }
        Registry registry = LocateRegistry.getRegistry(host, porta);
        ServicoJogo s = (ServicoJogo) registry.lookup(ServicoJogo.NOME_NO_REGISTRY);

        ClienteCallbackImpl cb = new ClienteCallbackImpl(ouvinte);
        try {
            token = s.conectar(nome, cb);
        } catch (RemoteException | NomeEmUsoException | RuntimeException e) {
            UnicastRemoteObject.unexportObject(cb, true);
            throw e;
        }
        servico = s;
        callback = cb;
        iniciarHeartbeat();
    }

    private void iniciarHeartbeat() {
        heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "heartbeat-cliente");
            t.setDaemon(true);
            return t;
        });
        heartbeat.scheduleAtFixedRate(() -> {
            try {
                servico.heartbeat(token);
                falhasSeguidasHeartbeat.set(0);
            } catch (SessaoInvalidaException e) { // o servidor já removeu esta sessão: não adianta insistir
                perderConexao();
            } catch (RemoteException e) {
                LOG.log(Level.WARNING, "Falha no heartbeat", e);          // ← mudou (era SEVERE, "Erro inesperado")
                if (falhasSeguidasHeartbeat.incrementAndGet() >= LIMITE_FALHAS_HEARTBEAT) {
                    perderConexao();
                }
            } catch (RuntimeException e) {                                // ← voltou (este bloco inteiro)
                LOG.log(Level.SEVERE, "Erro inesperado no heartbeat", e);
            }
        }, INTERVALO_HEARTBEAT_SEGUNDOS, INTERVALO_HEARTBEAT_SEGUNDOS, TimeUnit.SECONDS);
    }

    public synchronized void desconectar() {
        if (token == null) {
            return;
        }
        if (heartbeat != null) {
            heartbeat.shutdownNow();
        }
        try {
            servico.desconectar(token);
        } catch (RemoteException | JogoException e) {
            LOG.log(Level.WARNING, "Falha ao desconectar do servidor", e);
        }
        try {
            UnicastRemoteObject.unexportObject(callback, true);
        } catch (RemoteException e) {
            LOG.log(Level.WARNING, "Falha ao desexportar callback", e);
        }
        token = null;
        servico = null;
        callback = null;
    }

    /** Chamado (em thread de fundo) uma única vez quando a conexão com o servidor é considerada perdida. */
    public void setAoPerderConexao(Runnable aoPerderConexao) {
        this.aoPerderConexao = aoPerderConexao;
    }
    public boolean isConexaoPerdida() {
        return conexaoPerdida.get();
    }

    /**
      * As telas chamam isto quando uma chamada remota falha. Se a falha indica conexão perdida (ver
      * {@link TradutorErros#indicaConexaoPerdida}), dispara o aviso de conexão perdida; senão, não faz nada.
      */
    public void informarFalha(Throwable falha) {
        if (TradutorErros.indicaConexaoPerdida(falha)) {
            perderConexao();
        }
            }

    private void perderConexao() {
            if (!conexaoPerdida.compareAndSet(false, true)) {
            return; // já avisado
        }
        ScheduledExecutorService h = heartbeat;
        if (h != null) {
            h.shutdownNow();
        }
        LOG.warning("Conexão com o servidor perdida");
        try {
            aoPerderConexao.run();
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "Erro ao tratar a conexão perdida", e);
        }
        }

    public String getHost() {
            return host;
        }

    public int getPorta() {
            return porta;
        }

    public String getIpLocal() {
            return ipLocal;
        }
    public ServicoJogo getServico() {
        return servico;
    }

    public String getToken() {
        return token;
    }
}
