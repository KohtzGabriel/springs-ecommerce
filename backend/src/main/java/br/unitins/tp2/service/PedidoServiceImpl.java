package br.unitins.tp2.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import br.unitins.tp2.dto.PedidoResponse;
import br.unitins.tp2.exception.ResourceConflictException;
import br.unitins.tp2.exception.ResourceNotFoundException;
import br.unitins.tp2.model.Cliente;
import br.unitins.tp2.model.Pedido;
import br.unitins.tp2.model.StatusVeiculo;
import br.unitins.tp2.model.Usuario;
import br.unitins.tp2.model.Veiculo;
import br.unitins.tp2.repository.PedidoRepository;
import br.unitins.tp2.repository.UsuarioRepository;
import br.unitins.tp2.repository.VeiculoRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class PedidoServiceImpl implements PedidoService {
    private static final String PENDENTE = "AGUARDANDO_PAGAMENTO";
    private static final String CANCELADO = "CANCELADO";
    private static final String EXPIRADO = "EXPIRADO";

    @Inject PedidoRepository pedidos;
    @Inject UsuarioRepository usuarios;
    @Inject VeiculoRepository veiculos;

    @Override
    @Transactional
    public PedidoResponse reservar(long usuarioId, long veiculoId) {
        Cliente cliente = cliente(usuarioId);
        Veiculo veiculo = veiculos.getEntityManager().find(Veiculo.class, veiculoId, LockModeType.PESSIMISTIC_WRITE);
        if (veiculo == null) throw new ResourceNotFoundException("Veículo não encontrado.");
        veiculos.getEntityManager().refresh(veiculo);
        if (!veiculo.isAtivo() || veiculo.getStatus() != StatusVeiculo.DISPONIVEL) {
            throw new ResourceConflictException("O veículo não está disponível para reserva.");
        }
        Instant agora = Instant.now();
        Pedido pedido = new Pedido();
        pedido.setCliente(cliente);
        pedido.setVeiculo(veiculo);
        pedido.setPreco(veiculo.getValorVenda());
        pedido.setCriadoEm(agora);
        pedido.setExpiraEm(agora.plus(Duration.ofDays(3)));
        pedido.setEstado(PENDENTE);
        veiculo.setStatus(StatusVeiculo.RESERVADO);
        pedidos.persistAndFlush(pedido);
        return resposta(pedido);
    }

    @Override
    @Transactional
    public List<PedidoResponse> listar(long usuarioId) {
        Cliente cliente = cliente(usuarioId);
        return pedidos.list("cliente.id = ?1 order by criadoEm desc", cliente.getId()).stream()
                .map(this::resposta).toList();
    }

    @Override
    @Transactional
    public PedidoResponse buscar(long usuarioId, long pedidoId) {
        return resposta(pedidoDoCliente(cliente(usuarioId), pedidoId));
    }

    @Override
    @Transactional
    public PedidoResponse cancelar(long usuarioId, long pedidoId) {
        Cliente cliente = cliente(usuarioId);
        Pedido pedido = pedidoDoCliente(cliente, pedidoId);
        Veiculo veiculo = veiculos.getEntityManager().find(Veiculo.class, pedido.getVeiculo().getId(), LockModeType.PESSIMISTIC_WRITE);
        pedidos.getEntityManager().refresh(pedido, LockModeType.PESSIMISTIC_WRITE);
        if (!PENDENTE.equals(pedido.getEstado())) {
            throw new ResourceConflictException("O pedido já foi encerrado.");
        }
        encerrar(pedido, veiculo, Instant.now().isBefore(pedido.getExpiraEm()) ? CANCELADO : EXPIRADO);
        return resposta(pedido);
    }

    @Override
    @Scheduled(every = "1m", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void expirarPendentes() {
        List<Long> ids = QuarkusTransaction.requiringNew().call(() -> pedidos.getEntityManager()
                .createQuery("select p.id from Pedido p where p.estado = :estado and p.expiraEm <= :agora", Long.class)
                .setParameter("estado", PENDENTE).setParameter("agora", Instant.now()).getResultList());
        for (Long id : ids) {
            QuarkusTransaction.requiringNew().run(() -> expirar(id));
        }
    }

    private void expirar(long id) {
        Pedido pedido = pedidos.findById(id);
        if (pedido == null) return;
        Veiculo veiculo = veiculos.getEntityManager().find(Veiculo.class, pedido.getVeiculo().getId(), LockModeType.PESSIMISTIC_WRITE);
        pedidos.getEntityManager().refresh(pedido, LockModeType.PESSIMISTIC_WRITE);
        if (PENDENTE.equals(pedido.getEstado()) && !pedido.getExpiraEm().isAfter(Instant.now())) {
            encerrar(pedido, veiculo, EXPIRADO);
        }
    }

    private void encerrar(Pedido pedido, Veiculo veiculo, String estado) {
        pedido.setEstado(estado);
        pedido.setEncerradoEm(Instant.now());
        if (veiculo.getStatus() == StatusVeiculo.RESERVADO) veiculo.setStatus(StatusVeiculo.DISPONIVEL);
    }

    private Cliente cliente(long usuarioId) {
        Usuario usuario = usuarios.findById(usuarioId);
        if (usuario == null || !usuario.isAtivo()) throw new ResourceNotFoundException("Cliente não encontrado.");
        return pedidos.getEntityManager().createQuery(
                "select c from Cliente c where c.pessoa.id = :pessoa and c.ativo = true", Cliente.class)
                .setParameter("pessoa", usuario.getPessoa().getId()).getResultStream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Cliente não encontrado."));
    }

    private Pedido pedidoDoCliente(Cliente cliente, long id) {
        return pedidos.find("id = ?1 and cliente.id = ?2", id, cliente.getId()).firstResultOptional()
                .orElseThrow(() -> new ResourceNotFoundException("Pedido não encontrado."));
    }

    private PedidoResponse resposta(Pedido p) {
        return new PedidoResponse(p.getId(), p.getVeiculo().getId(), p.getVeiculo().getModelo(),
                p.getVeiculo().getMarca().getNome(), p.getPreco(), p.getCriadoEm(), p.getExpiraEm(),
                p.getEstado(), p.getEncerradoEm());
    }
}
