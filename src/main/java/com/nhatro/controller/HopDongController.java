package com.nhatro.controller;

import com.nhatro.dto.HopDongRequestDTO;
import com.nhatro.dto.QuyetToanHopDongDTO;
import com.nhatro.entity.DatCho;
import com.nhatro.entity.HoaDon;
import com.nhatro.entity.HopDong;
import com.nhatro.entity.KhachThue;
import com.nhatro.entity.PhongTro;
import com.nhatro.exception.BusinessException;
import com.nhatro.repository.PhongTroRepository;
import com.nhatro.service.HopDongService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import com.nhatro.config.AuthInterceptor;
import com.nhatro.util.ContractHashUtil;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Controller xử lý các yêu cầu Web MVC cho phân hệ Quản lý Hợp đồng thuê phòng.
 * Phụ trách bởi: Bùi Trần Tấn Tài
 */
@Controller
@RequestMapping("/hop-dong")
public class HopDongController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "id", "maHopDong", "ngayBatDau", "ngayKetThuc", "tienDatCoc", "giaThueThoaThuan", "trangThai"
    );

    @Autowired
    private HopDongService hopDongService;

    @Autowired
    private PhongTroRepository phongTroRepository;

    /**
     * Danh sách hợp đồng thuê phòng với tìm kiếm, lọc theo trạng thái, sắp xếp và phân trang.
     */
    @GetMapping({"", "/"})
    public String index(@RequestParam(required = false) String keyword,
                        @RequestParam(required = false) String trangThai,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(defaultValue = "id,desc") String sort,
                        Model model) {

        String safeSort = "id,desc";
        Sort sortObj = Sort.by(Sort.Direction.DESC, "id");
        if (sort != null && sort.contains(",")) {
            String[] parts = sort.split(",");
            String field = parts[0].trim();
            if (ALLOWED_SORT_FIELDS.contains(field)) {
                String dirStr = (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim())) ? "asc" : "desc";
                Sort.Direction direction = "asc".equals(dirStr) ? Sort.Direction.ASC : Sort.Direction.DESC;
                sortObj = Sort.by(direction, field);
                safeSort = field + "," + dirStr;
            }
        }

        Pageable pageable = PageRequest.of(Math.max(page, 0), size > 0 ? size : 10, sortObj);
        Page<HopDong> pageData = hopDongService.timKiem(keyword, trangThai, pageable);

        model.addAttribute("pageData", pageData);
        model.addAttribute("keyword", keyword != null ? keyword : "");
        model.addAttribute("trangThai", trangThai != null ? trangThai : "");
        model.addAttribute("sort", safeSort);
        model.addAttribute("activeMenu", "hop-dong");

        // Số liệu KPI (tổng độc lập bộ lọc)
        model.addAttribute("totalContracts", hopDongService.demTongHopDong());
        model.addAttribute("countHieuLuc", hopDongService.demHieuLuc());
        model.addAttribute("countHetHan", hopDongService.demHetHan());
        model.addAttribute("countDaThanhLy", hopDongService.demDaThanhLy());
        model.addAttribute("countSapHetHan", hopDongService.demHopDongSapHetHan(15));
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("ngayCanhBao", LocalDate.now().plusDays(15));

        return "hop-dong/index";
    }

    /**
     * Kích hoạt quét thủ công các hợp đồng đã quá hạn kết thúc để chuyển sang HET_HAN.
     */
    @PostMapping("/quet-het-han")
    public String quetHopDongHetHan(RedirectAttributes redirectAttributes) {
        try {
            int count = hopDongService.quetVaDanhDauHopDongHetHan();
            if (count > 0) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã quét và tự động chuyển " + count + " hợp đồng quá hạn sang trạng thái HẾT HẠN.");
            } else {
                redirectAttributes.addFlashAttribute("infoMessage",
                        "Hiện không có hợp đồng hiệu lực nào bị quá ngày kết thúc.");
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", "Lỗi khi quét hợp đồng hết hạn: " + e.getMessage());
        }
        return "redirect:/hop-dong";
    }

    /**
     * Form lập hợp đồng thuê phòng mới.
     * Tự động nhận diện và pre-fill dữ liệu nếu chuyển tiếp từ Đặt giữ chỗ hoặc chọn phòng cụ thể.
     */
    @GetMapping("/them-moi")
    public String hienThiFormThemMoi(@RequestParam(required = false) Integer phongId,
                                    @RequestParam(required = false) Integer khachId,
                                    Model model) {
        HopDongRequestDTO requestDTO = new HopDongRequestDTO();
        requestDTO.setNgayBatDau(LocalDate.now());
        requestDTO.setNgayKetThuc(LocalDate.now().plusMonths(6));
        requestDTO.setChuKyThanhToan(1);

        if (phongId != null) {
            requestDTO.setPhongId(phongId);
            phongTroRepository.findById(phongId).ifPresent(p -> {
                requestDTO.setGiaThueThoaThuan(p.getGiaThue());
                requestDTO.setTienDatCoc(p.getGiaThue()); // Mặc định cọc 1 tháng tiền phòng

                // Nếu phòng đang DA_DAT, tìm khách đã đặt giữ chỗ để tự động gắn vào form
                Optional<DatCho> optDatCho = hopDongService.timDatChoDangGiuCuaPhong(phongId);
                optDatCho.ifPresent(dc -> {
                    requestDTO.setKhachId(dc.getKhachThue().getId());
                    model.addAttribute("thongTinDatCho", dc);
                });
            });
        }

        if (khachId != null) {
            requestDTO.setKhachId(khachId);
        }

        List<PhongTro> danhSachPhong = hopDongService.layDanhSachPhongCoTheLapHopDong();
        List<KhachThue> danhSachKhach = hopDongService.layDanhSachKhachThue();

        model.addAttribute("hopDongRequest", requestDTO);
        model.addAttribute("danhSachPhong", danhSachPhong);
        model.addAttribute("danhSachKhach", danhSachKhach);
        model.addAttribute("activeMenu", "hop-dong");

        return "hop-dong/form";
    }

    /**
     * Lưu hợp đồng thuê phòng mới.
     */
    @PostMapping("/luu")
    public String luuHopDong(@ModelAttribute("hopDongRequest") HopDongRequestDTO requestDTO,
                             BindingResult bindingResult,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        validateHopDongRequest(requestDTO, bindingResult);
        if (bindingResult.hasErrors()) {
            prepareHopDongFormModel(model, requestDTO.getPhongId());
            return "hop-dong/form";
        }

        try {
            HopDong saved = hopDongService.taoHopDong(requestDTO);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Lập hợp đồng thành công! Mã hợp đồng: " + saved.getMaHopDong()
                            + " (Phòng: " + saved.getPhongTro().getMaPhong()
                            + ", Khách: " + saved.getKhachThue().getHoTen() + ").");
            return "redirect:/hop-dong/" + saved.getId();
        } catch (BusinessException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "Không thể lập hợp đồng.";
            if (msg.contains("giữ chỗ")) {
                bindingResult.rejectValue("khachId", "mismatch", msg);
            } else if (msg.contains("Mã hợp đồng")) {
                bindingResult.rejectValue("maHopDong", "duplicate", msg);
            }
            model.addAttribute("errorMessage", msg);
            prepareHopDongFormModel(model, requestDTO.getPhongId());
            return "hop-dong/form";
        } catch (Exception e) {
            model.addAttribute("errorMessage", "Lỗi tạo hợp đồng: " + e.getMessage());
            prepareHopDongFormModel(model, requestDTO.getPhongId());
            return "hop-dong/form";
        }
    }

    private void prepareHopDongFormModel(Model model, Integer phongId) {
        if (phongId != null) {
            hopDongService.timDatChoDangGiuCuaPhong(phongId)
                    .ifPresent(dc -> model.addAttribute("thongTinDatCho", dc));
        }
        model.addAttribute("danhSachPhong", hopDongService.layDanhSachPhongCoTheLapHopDong());
        model.addAttribute("danhSachKhach", hopDongService.layDanhSachKhachThue());
        model.addAttribute("activeMenu", "hop-dong");
    }

    private void validateHopDongRequest(HopDongRequestDTO requestDTO, BindingResult bindingResult) {
        if (!bindingResult.hasFieldErrors("phongId") && requestDTO.getPhongId() == null) {
            bindingResult.rejectValue("phongId", "required", "Vui lòng chọn phòng trọ.");
        }
        if (!bindingResult.hasFieldErrors("khachId") && requestDTO.getKhachId() == null) {
            bindingResult.rejectValue("khachId", "required", "Vui lòng chọn khách thuê đứng tên hợp đồng.");
        }
        if (!bindingResult.hasFieldErrors("ngayBatDau") && requestDTO.getNgayBatDau() == null) {
            bindingResult.rejectValue("ngayBatDau", "required", "Ngày bắt đầu hợp đồng không được để trống.");
        }
        if (!bindingResult.hasFieldErrors("ngayKetThuc") && requestDTO.getNgayKetThuc() == null) {
            bindingResult.rejectValue("ngayKetThuc", "required", "Ngày kết thúc hợp đồng không được để trống.");
        }
        if (!bindingResult.hasFieldErrors("ngayBatDau") && !bindingResult.hasFieldErrors("ngayKetThuc")
                && requestDTO.getNgayBatDau() != null && requestDTO.getNgayKetThuc() != null
                && !requestDTO.getNgayKetThuc().isAfter(requestDTO.getNgayBatDau())) {
            bindingResult.rejectValue("ngayKetThuc", "invalid", "Ngày kết thúc hợp đồng phải sau ngày bắt đầu.");
        }
        if (!bindingResult.hasFieldErrors("chuKyThanhToan")
                && (requestDTO.getChuKyThanhToan() == null || requestDTO.getChuKyThanhToan() <= 0)) {
            bindingResult.rejectValue("chuKyThanhToan", "invalid", "Chu kỳ thanh toán không hợp lệ.");
        }
        if (!bindingResult.hasFieldErrors("giaThueThoaThuan")
                && (requestDTO.getGiaThueThoaThuan() == null || requestDTO.getGiaThueThoaThuan().compareTo(BigDecimal.ZERO) <= 0)) {
            bindingResult.rejectValue("giaThueThoaThuan", "invalid", "Giá thuê thỏa thuận phải lớn hơn 0.");
        }
        if (!bindingResult.hasFieldErrors("tienDatCoc")
                && (requestDTO.getTienDatCoc() == null || requestDTO.getTienDatCoc().compareTo(BigDecimal.ZERO) < 0)) {
            bindingResult.rejectValue("tienDatCoc", "invalid", "Tiền đặt cọc không được nhỏ hơn 0.");
        }
        if (requestDTO.getMaHopDong() != null && !requestDTO.getMaHopDong().trim().isEmpty()) {
            String maHopDong = requestDTO.getMaHopDong().trim();
            if (maHopDong.length() > 30) {
                bindingResult.rejectValue("maHopDong", "maxlength", "Mã hợp đồng không được vượt quá 30 ký tự.");
            } else if (hopDongService.timTheoMaHopDong(maHopDong).isPresent()) {
                bindingResult.rejectValue("maHopDong", "duplicate", "Mã hợp đồng đã tồn tại trong hệ thống.");
            }
        }
    }

    /**
     * Xem thông tin chi tiết một hợp đồng thuê phòng, bao gồm chứng thư và mã băm toàn vẹn SHA-256.
     * Khách thuê (TENANT) chỉ được phép xem hợp đồng đứng tên mình (read-only).
     */
    @GetMapping("/{id}")
    public String xemChiTiet(@PathVariable Integer id,
                             @RequestParam(required = false) String check,
                             HttpServletRequest request,
                             HttpSession session,
                             Model model, RedirectAttributes redirectAttributes) {
        Optional<HopDong> opt = hopDongService.timTheoId(id);
        if (opt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy hợp đồng với ID: " + id);
            return isTenant(session) ? "redirect:/tenant/contracts" : "redirect:/hop-dong";
        }

        HopDong hd = opt.get();
        if (!canTenantViewContract(session, hd)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bạn không có quyền xem hợp đồng của khách thuê khác.");
            return "redirect:/tenant/contracts";
        }

        String hash = hopDongService.tinhMaBamToanVen(hd);
        String scheme = request.getScheme();
        String serverName = request.getServerName();
        int serverPort = request.getServerPort();
        String contextPath = request.getContextPath();
        String portStr = (("http".equals(scheme) && serverPort == 80) || ("https".equals(scheme) && serverPort == 443)) ? "" : ":" + serverPort;
        String baseUrl = scheme + "://" + serverName + portStr + contextPath;

        String linkXacThuc = baseUrl + "/hop-dong/xac-thuc/" + hd.getMaHopDong();
        String qrUrl = ContractHashUtil.buildQrCodeUrl(linkXacThuc);

        model.addAttribute("hopDong", hd);
        model.addAttribute("maBamToanVen", hash);
        model.addAttribute("linkXacThuc", linkXacThuc);
        model.addAttribute("qrCodeUrl", qrUrl);
        model.addAttribute("activeMenu", isTenant(session) ? "tenant-contracts" : "hop-dong");

        if ("true".equalsIgnoreCase(check)) {
            model.addAttribute("daKiemTraToanVen", true);
        }
        return "hop-dong/detail";
    }

    /**
     * Trang tra cứu & xác thực hợp đồng công khai (cho phép nhập mã hợp đồng và mã băm SHA-256 để đối soát).
     */
    @GetMapping("/xac-thuc")
    public String trangTraCuuXacThuc(@RequestParam(required = false) String maHopDong,
                                     @RequestParam(required = false) String hash,
                                     HttpServletRequest request,
                                     Model model) {
        return xuLyTraCuuXacThuc(maHopDong, hash, request, model);
    }

    /**
     * Tra cứu công khai và chứng thực tính toàn vẹn của hợp đồng qua mã hợp đồng (quét từ mã QR).
     */
    @GetMapping("/xac-thuc/{maHopDong}")
    public String xacThucHopDong(@PathVariable String maHopDong,
                                 @RequestParam(required = false) String hash,
                                 HttpServletRequest request,
                                 Model model) {
        return xuLyTraCuuXacThuc(maHopDong, hash, request, model);
    }

    private String xuLyTraCuuXacThuc(String maHopDong, String hashInput,
                                     HttpServletRequest request, Model model) {
        String cleanCode = maHopDong != null ? maHopDong.trim() : "";
        String cleanHash = hashInput != null ? hashInput.trim() : "";
        model.addAttribute("maHopDongInput", cleanCode);
        model.addAttribute("hashInput", cleanHash);

        if (cleanCode.isEmpty()) {
            model.addAttribute("daTraCuu", false);
            return "hop-dong/xac-thuc";
        }

        model.addAttribute("daTraCuu", true);
        Optional<HopDong> opt = hopDongService.timTheoMaHopDong(cleanCode);
        if (opt.isEmpty()) {
            model.addAttribute("timThay", false);
            model.addAttribute("maHopDong", cleanCode);
            return "hop-dong/xac-thuc";
        }

        HopDong hd = opt.get();
        String actualHash = hopDongService.tinhMaBamToanVen(hd);
        boolean daNhapHash = !cleanHash.isEmpty();
        boolean hashKhop = daNhapHash && ContractHashUtil.verifyContractHash(hd, cleanHash);

        model.addAttribute("timThay", true);
        model.addAttribute("hopDong", hd);
        model.addAttribute("tenKhachCheMo", ContractHashUtil.maskFullName(
                hd.getKhachThue() != null ? hd.getKhachThue().getHoTen() : ""));
        model.addAttribute("maBamCheMo", ContractHashUtil.maskHash(actualHash));
        model.addAttribute("daNhapHash", daNhapHash);
        model.addAttribute("hashKhop", hashKhop);
        return "hop-dong/xac-thuc";
    }

    /**
     * Xem trước văn bản hợp đồng chuẩn khổ A4 kèm chức năng xuất file PDF.
     * Khách thuê (TENANT) chỉ được xem hợp đồng của chính mình.
     */
    @GetMapping("/{id}/xem-truoc")
    public String xemTruocHopDong(@PathVariable Integer id,
                                  HttpServletRequest request,
                                  HttpSession session,
                                  Model model,
                                  RedirectAttributes redirectAttributes) {
        Optional<HopDong> opt = hopDongService.timTheoId(id);
        if (opt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy hợp đồng với ID: " + id);
            return isTenant(session) ? "redirect:/tenant/contracts" : "redirect:/hop-dong";
        }

        HopDong hd = opt.get();
        if (!canTenantViewContract(session, hd)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Bạn không có quyền xem hợp đồng của khách thuê khác.");
            return "redirect:/tenant/contracts";
        }

        String hash = hopDongService.tinhMaBamToanVen(hd);
        String scheme = request.getScheme();
        String serverName = request.getServerName();
        int serverPort = request.getServerPort();
        String contextPath = request.getContextPath();
        String portStr = (("http".equals(scheme) && serverPort == 80) || ("https".equals(scheme) && serverPort == 443)) ? "" : ":" + serverPort;
        String baseUrl = scheme + "://" + serverName + portStr + contextPath;

        String linkXacThuc = baseUrl + "/hop-dong/xac-thuc/" + hd.getMaHopDong();
        String qrUrl = ContractHashUtil.buildQrCodeUrl(linkXacThuc);

        model.addAttribute("hopDong", hd);
        model.addAttribute("maBamToanVen", hash);
        model.addAttribute("linkXacThuc", linkXacThuc);
        model.addAttribute("qrCodeUrl", qrUrl);
        return "hop-dong/preview";
    }

    private boolean isTenant(HttpSession session) {
        if (session == null) return false;
        Object role = session.getAttribute(AuthInterceptor.SESSION_ROLE);
        return role != null && "TENANT".equalsIgnoreCase(String.valueOf(role));
    }

    private boolean canTenantViewContract(HttpSession session, HopDong hd) {
        if (!isTenant(session)) {
            return true;
        }
        Object khachIdObj = session.getAttribute(AuthInterceptor.SESSION_KHACH_ID);
        if (khachIdObj == null || hd.getKhachThue() == null || hd.getKhachThue().getId() == null) {
            return false;
        }
        return Integer.valueOf(String.valueOf(khachIdObj)).equals(hd.getKhachThue().getId());
    }

    /**
     * Gia hạn hợp đồng thuê phòng.
     */
    @PostMapping("/{id}/gia-han")
    public String giaHanHopDong(@PathVariable Integer id,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate ngayKetThucMoi,
                                RedirectAttributes redirectAttributes) {
        try {
            HopDong hd = hopDongService.giaHanHopDong(id, ngayKetThucMoi);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Gia hạn hợp đồng " + hd.getMaHopDong() + " thành công đến ngày " + ngayKetThucMoi + ".");
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", "Lỗi khi gia hạn hợp đồng: " + e.getMessage());
        }
        return "redirect:/hop-dong/" + id;
    }

    /**
     * Hiển thị màn hình Bảng quyết toán tiền cọc trước khi thanh lý hợp đồng.
     */
    @GetMapping("/{id}/thanh-ly")
    public String hienThiBangQuyetToan(@PathVariable Integer id, Model model, RedirectAttributes redirectAttributes) {
        try {
            HopDong hopDong = hopDongService.timTheoId(id)
                    .orElseThrow(() -> new BusinessException("Không tìm thấy hợp đồng ID: " + id));
            if (HopDongService.TRANG_THAI_DA_THANH_LY.equals(hopDong.getTrangThai())) {
                redirectAttributes.addFlashAttribute("infoMessage", "Hợp đồng " + hopDong.getMaHopDong() + " đã được thanh lý.");
                return "redirect:/hop-dong/" + id;
            }

            QuyetToanHopDongDTO quyetToan = hopDongService.tinhQuyetToanHopDong(id);
            List<HoaDon> hoaDonChuaThanhToan = hopDongService.layHoaDonChuaThanhToan(id);

            model.addAttribute("hopDong", hopDong);
            model.addAttribute("quyetToan", quyetToan);
            model.addAttribute("hoaDonChuaThanhToan", hoaDonChuaThanhToan);
            model.addAttribute("activeMenu", "hop-dong");
            return "hop-dong/quyet-toan";
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/hop-dong";
        }
    }

    /**
     * Thanh lý hợp đồng thuê phòng kèm quyết toán tiền cọc và giải phóng phòng về TRONG.
     */
    @PostMapping("/{id}/thanh-ly")
    public String thanhLyHopDong(@PathVariable Integer id,
                                 @ModelAttribute("quyetToan") QuyetToanHopDongDTO quyetToanRequest,
                                 RedirectAttributes redirectAttributes) {
        try {
            QuyetToanHopDongDTO ketQua = hopDongService.thanhLyKemQuyetToan(id, quyetToanRequest);
            String msg = String.format(
                    "Đã thanh lý hợp đồng %s và trả phòng %s về trạng thái TRỐNG. "
                            + "Quyết toán cọc: Cọc ban đầu %,d đ | Nợ HĐ đã trừ: %,d đ | Khấu trừ hư hại: %,d đ | Thực hoàn khách: %,d đ.",
                    ketQua.getMaHopDong(),
                    ketQua.getMaPhong(),
                    ketQua.getTienDatCocBanDau().longValue(),
                    ketQua.getTongNoHoaDon().longValue(),
                    ketQua.getChiPhiKhauTru().longValue(),
                    ketQua.getTienThucHoan().longValue()
            );
            redirectAttributes.addFlashAttribute("successMessage", msg);
            return "redirect:/hop-dong/" + id;
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/hop-dong/" + id + "/thanh-ly";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", "Lỗi khi thanh lý hợp đồng: " + e.getMessage());
            return "redirect:/hop-dong";
        }
    }

    /**
     * Xóa hợp đồng thuê phòng (tuân thủ nghiêm ngặt ràng buộc chặn xóa nếu đã có hóa đơn).
     */
    @PostMapping("/{id}/xoa")
    public String xoaHopDong(@PathVariable Integer id, RedirectAttributes redirectAttributes) {
        try {
            hopDongService.xoaHopDong(id);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xóa hợp đồng thành công.");
        } catch (BusinessException e) {
            // Ném đúng thông báo chuẩn: "Không thể xóa hợp đồng đã phát sinh hóa đơn thu tiền..."
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", "Lỗi khi xóa hợp đồng: " + e.getMessage());
        }
        return "redirect:/hop-dong";
    }
}
