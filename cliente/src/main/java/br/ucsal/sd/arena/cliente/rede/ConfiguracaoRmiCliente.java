package br.ucsal.sd.arena.cliente.rede;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.rmi.server.RMISocketFactory;

/**
 * Limites de tempo do RMI no cliente, para que "servidor fora do ar" vire um erro em segundos e não um travamento.
 * Precisa ser chamada UMA vez, antes de qualquer uso do RMI (primeira linha do main).
 */
public final class ConfiguracaoRmiCliente {

    /** Tempo máximo para abrir a conexão com o servidor. */
    public static final int TIMEOUT_CONEXAO_MS = 5000;
    /**
     * Tempo máximo esperando o servidor responder. O RMI tenta duas vezes, então um servidor que não responde
     * produz o erro depois de cerca de 2 x este valor.
     */
    public static final int TIMEOUT_RESPOSTA_MS = 5000;

    private static boolean aplicada;

    private ConfiguracaoRmiCliente() {
    }

    public static synchronized void aplicar() {
        if (aplicada) {
            return;
        }
        aplicada = true;
        System.setProperty("sun.rmi.transport.tcp.responseTimeout", String.valueOf(TIMEOUT_RESPOSTA_MS));
        System.setProperty("sun.rmi.transport.tcp.handshakeTimeout", String.valueOf(TIMEOUT_RESPOSTA_MS));
        try {
            RMISocketFactory.setSocketFactory(new FabricaComTimeout());
        } catch (IOException e) {
            // já existe uma fábrica definida: segue sem o timeout de conexão
        }
    }

    /** Igual à fábrica padrão, mas com limite de tempo para conectar. */
    private static final class FabricaComTimeout extends RMISocketFactory {

        @Override
        public Socket createSocket(String host, int porta) throws IOException {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(host, porta), TIMEOUT_CONEXAO_MS);
            } catch (IOException e) {
                socket.close();
                throw e;
            }
            return socket;
        }

        @Override
        public ServerSocket createServerSocket(int porta) throws IOException {
            return new ServerSocket(porta); // usado ao exportar o callback do cliente
        }
    }
}