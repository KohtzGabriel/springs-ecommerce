package br.unitins.tp2.service;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import br.unitins.tp2.exception.ResourceConflictException;
import br.unitins.tp2.exception.ResourceNotFoundException;
import br.unitins.tp2.model.*;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

@QuarkusTest
class PedidoServiceTest {
    @Inject PedidoService pedidos;
    @Inject EntityManager em;

    record Dados(long usuario, long outro, long veiculo) {}

    private Dados criarDados() {
        return QuarkusTransaction.requiringNew().call(() -> {
            String sufixo = UUID.randomUUID().toString().substring(0, 8);
            PessoaFisica pessoa = pessoa("a" + sufixo, cpf());
            PessoaFisica outra = pessoa("b" + sufixo, cpf());
            Usuario primeiro = usuario(pessoa);
            Usuario segundo = usuario(outra);
            Marca marca = new Marca();
            marca.setNome("Marca " + sufixo);
            em.persist(marca);
            Veiculo v = new Veiculo();
            v.setMarca(marca);
            v.setModelo("Modelo " + sufixo);
            v.setDescricao("Veículo de teste");
            v.setAnoFabricacao(2025);
            v.setAnoModelo(2026);
            v.setCor("Prata");
            v.setChassi(UUID.randomUUID().toString().replace("-", "").substring(0, 17));
            v.setQuilometragem(0);
            v.setValorCusto(new BigDecimal("100.00"));
            v.setValorVenda(new BigDecimal("200.00"));
            em.persist(v);
            em.flush();
            return new Dados(primeiro.getId(), segundo.getId(), v.getId());
        });
    }

    private PessoaFisica pessoa(String nome, String cpf) {
        PessoaFisica pessoa = new PessoaFisica();
        pessoa.setNome(nome);
        pessoa.setEmail(nome + "@example.test");
        pessoa.setCpf(cpf);
        pessoa.setDataNascimento(LocalDate.of(1990, 1, 1));
        em.persist(pessoa);
        Cliente cliente = new Cliente();
        cliente.setPessoa(pessoa);
        em.persist(cliente);
        return pessoa;
    }

    private String cpf() {
        return String.format("%011d", Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 100_000_000_000L));
    }

    private Usuario usuario(PessoaFisica pessoa) {
        Usuario usuario = new Usuario();
        usuario.setPessoa(pessoa);
        usuario.setLogin(pessoa.getEmail());
        usuario.setPerfis(Set.of(Perfil.CLIENTE));
        em.persist(usuario);
        return usuario;
    }

    @Test
    void reservaBloqueiaOutraContaECancelamentoLibera() {
        Dados d = criarDados();
        var pedido = pedidos.reservar(d.usuario(), d.veiculo());
        assertEquals("AGUARDANDO_PAGAMENTO", pedido.estado());
        assertEquals(new BigDecimal("200.00"), pedido.preco());
        assertThrows(ResourceConflictException.class, () -> pedidos.reservar(d.outro(), d.veiculo()));
        assertThrows(ResourceNotFoundException.class, () -> pedidos.buscar(d.outro(), pedido.id()));
        assertThrows(ResourceNotFoundException.class, () -> pedidos.cancelar(d.outro(), pedido.id()));
        assertEquals("CANCELADO", pedidos.cancelar(d.usuario(), pedido.id()).estado());
        assertEquals("AGUARDANDO_PAGAMENTO", pedidos.reservar(d.outro(), d.veiculo()).estado());
    }

    @Test
    void expiracaoRepetidaNaoLiberaReservaPosterior() {
        Dados d = criarDados();
        var primeiro = pedidos.reservar(d.usuario(), d.veiculo());
        QuarkusTransaction.requiringNew().run(() -> em.find(Pedido.class, primeiro.id()).setExpiraEm(Instant.now().minusSeconds(1)));
        pedidos.expirarPendentes();
        assertEquals("EXPIRADO", pedidos.buscar(d.usuario(), primeiro.id()).estado());
        var segundo = pedidos.reservar(d.outro(), d.veiculo());
        pedidos.expirarPendentes();
        assertEquals("AGUARDANDO_PAGAMENTO", pedidos.buscar(d.outro(), segundo.id()).estado());
        assertThrows(ResourceConflictException.class, () -> pedidos.reservar(d.usuario(), d.veiculo()));
    }

    @Test
    void duasReservasSimultaneasAceitamUma() throws Exception {
        Dados d = criarDados();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var inicio = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Boolean> primeiro = () -> reservarApos(inicio, d.usuario(), d.veiculo());
            java.util.concurrent.Callable<Boolean> segundo = () -> reservarApos(inicio, d.outro(), d.veiculo());
            var a = pool.submit(primeiro);
            var b = pool.submit(segundo);
            inicio.countDown();
            assertNotEquals(a.get(), b.get());
        }
    }

    private boolean reservarApos(java.util.concurrent.CountDownLatch inicio, long usuario, long veiculo) throws Exception {
        inicio.await();
        try {
            pedidos.reservar(usuario, veiculo);
            return true;
        } catch (ResourceConflictException e) {
            return false;
        }
    }
}
