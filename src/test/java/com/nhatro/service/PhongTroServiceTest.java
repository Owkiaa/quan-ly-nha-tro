package com.nhatro.service;

import com.nhatro.entity.PhongTro;
import com.nhatro.exception.BusinessException;
import com.nhatro.repository.DatChoRepository;
import com.nhatro.repository.HopDongRepository;
import com.nhatro.repository.PhongTroRepository;
import com.nhatro.repository.YeuCauSuaChuaRepository;
import com.nhatro.service.impl.PhongTroServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PhongTroServiceTest {

    @Mock
    private PhongTroRepository phongTroRepository;

    @Mock
    private HopDongRepository hopDongRepository;

    @Mock
    private DatChoRepository datChoRepository;

    @Mock
    private YeuCauSuaChuaRepository yeuCauSuaChuaRepository;

    @InjectMocks
    private PhongTroServiceImpl phongTroService;

    @Test
    void buildAndParseMaPhong_standardAndInvalidCases() {
        assertEquals("P106", PhongTro.buildMaPhong(1, 6));
        assertEquals("P501", PhongTro.buildMaPhong(5, 1));
        assertEquals("P999", PhongTro.buildMaPhong(9, 99));

        assertThrows(IllegalArgumentException.class, () -> PhongTro.buildMaPhong(0, 1));
        assertThrows(IllegalArgumentException.class, () -> PhongTro.buildMaPhong(10, 1));
        assertThrows(IllegalArgumentException.class, () -> PhongTro.buildMaPhong(1, 0));
        assertThrows(IllegalArgumentException.class, () -> PhongTro.buildMaPhong(1, 100));

        PhongTro p = new PhongTro();
        p.setMaPhong("p204");
        assertEquals(2, p.getTang());
        assertEquals(4, p.getSoThuTuPhong());
        assertEquals("Tầng 2", p.getTenTang());

        PhongTro legacy = new PhongTro();
        legacy.setMaPhong("VIP-01");
        assertNull(legacy.getTang());
        assertNull(legacy.getSoThuTuPhong());
        assertNull(legacy.getTenTang());
    }

    @Test
    void getNextSttByFloor_suggestsNextRoomPerFloorAndHandlesEmptyOrGap() {
        when(phongTroRepository.findAllMaPhong()).thenReturn(
                List.of("P101", "P102", "P105", "P201", "P399", "VIP01")
        );

        Map<Integer, Integer> next = phongTroService.getNextSttByFloor();

        assertEquals(6, next.get(1));
        assertEquals(2, next.get(2));
        assertEquals(1, next.get(3)); // 99 đã dùng -> quay lại tìm số nhỏ nhất chưa dùng (01)
        assertEquals(1, next.get(4)); // tầng chưa có phòng -> gợi ý 01
        assertEquals(1, next.get(9));
    }

    @Test
    void getAvailableFloors_returnsDistinctSortedFloors() {
        when(phongTroRepository.findAllMaPhong()).thenReturn(
                List.of("P401", "P101", "P102", "P205", "LEGACY")
        );

        assertEquals(List.of(1, 2, 4), phongTroService.getAvailableFloors());
    }

    @Test
    void search_withFloorDelegatesToPatternQuery() {
        Pageable pageable = PageRequest.of(0, 40);
        Page<PhongTro> expected = new PageImpl<>(List.of());
        when(phongTroRepository.searchByFilter("10", "TRONG", "P2__", pageable)).thenReturn(expected);

        Page<PhongTro> actual = phongTroService.search("10", "TRONG", 2, pageable);

        assertSame(expected, actual);
        verify(phongTroRepository).searchByFilter("10", "TRONG", "P2__", pageable);
    }

    @Test
    void create_normalizesAndRejectsDuplicateOrInvalidStatus() {
        PhongTro p = new PhongTro();
        p.setMaPhong(" p106 ");
        p.setTenPhong("  Phòng 106  ");
        p.setGiaThue(new BigDecimal("2500000"));
        p.setTrangThai("TRONG");

        when(phongTroRepository.existsByMaPhong("P106")).thenReturn(false);
        when(phongTroRepository.save(any(PhongTro.class))).thenAnswer(inv -> inv.getArgument(0));

        PhongTro saved = phongTroService.create(p, null);
        assertEquals("P106", saved.getMaPhong());
        assertEquals("Phòng 106", saved.getTenPhong());

        when(phongTroRepository.existsByMaPhong("P106")).thenReturn(true);
        assertThrows(BusinessException.class, () -> phongTroService.create(p, null));

        PhongTro invalidStatus = new PhongTro();
        invalidStatus.setMaPhong("P107");
        invalidStatus.setTenPhong("Phòng 107");
        invalidStatus.setGiaThue(new BigDecimal("2500000"));
        invalidStatus.setTrangThai("DA_THUE");
        when(phongTroRepository.existsByMaPhong("P107")).thenReturn(false);
        assertThrows(BusinessException.class, () -> phongTroService.create(invalidStatus, null));
    }
}
