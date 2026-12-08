package br.unitins.tp2.service;

import java.util.List;
import br.unitins.tp2.dto.PedidoResponse;

public interface PedidoService {
    PedidoResponse reservar(long usuarioId, long veiculoId);
    List<PedidoResponse> listar(long usuarioId);
    PedidoResponse buscar(long usuarioId, long pedidoId);
    PedidoResponse cancelar(long usuarioId, long pedidoId);
    void expirarPendentes();
}
