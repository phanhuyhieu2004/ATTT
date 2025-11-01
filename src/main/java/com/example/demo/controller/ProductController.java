package com.example.demo.controller;

import com.example.demo.model.Product;
import com.example.demo.model.User;
import com.example.demo.model.ProductDTO; // Thêm DTO
import com.example.demo.repository.ProductRepository;
import com.example.demo.service.AuditService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@RestController
@RequestMapping("/products")
public class ProductController {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private AuditService auditService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> createProduct(@AuthenticationPrincipal User user,
                                           @RequestPart("product") ProductDTO productDTO,
                                           @RequestPart("file") MultipartFile file) {
        try {
            if (file.isEmpty()) {
                return ResponseEntity.badRequest().body("File is required");
            }

            // Sử dụng đường dẫn tương đối dựa trên thư mục static
            String uploadDir = "static/uploads/";
            String absolutePath = new java.io.File(uploadDir).getAbsolutePath();
            Files.createDirectories(Paths.get(absolutePath));
            String filePath = absolutePath + File.separator + file.getOriginalFilename();
            file.transferTo(new File(filePath));

            String fileHash = computeSHA256(filePath);

            Product product = new Product();
            product.setName(productDTO.getName());
            product.setDescription(productDTO.getDescription());
            product.setOwner(user);
            product.setFilePath(filePath); // Lưu đường dẫn tuyệt đối
            product.setFileHash(fileHash);

            Product saved = productRepository.save(product);
            auditService.logAction("CREATE_PRODUCT", "Product created: ID " + saved.getId(), user);
            return ResponseEntity.ok(saved);
        } catch (IOException | NoSuchAlgorithmException e) {
            return ResponseEntity.status(500).body("Error processing file: " + e.getMessage());
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getProduct(@PathVariable Long id, @AuthenticationPrincipal User user)
            throws IOException, NoSuchAlgorithmException {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Product not found"));
        if (!product.getOwner().equals(user) && user.getRole() != com.example.demo.model.Role.ADMIN) {
            throw new AccessDeniedException("Unauthorized");
        }
        String currentHash = computeSHA256(product.getFilePath());
        if (!currentHash.equals(product.getFileHash())) {
            return ResponseEntity.status(400).body("File integrity compromised");
        }
        return ResponseEntity.ok(product);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateProduct(@PathVariable Long id, @AuthenticationPrincipal User user,
                                           @RequestBody ProductDTO update) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Product not found"));
        if (!product.getOwner().equals(user) && user.getRole() != com.example.demo.model.Role.ADMIN) {
            throw new AccessDeniedException("Unauthorized");
        }
        product.setName(update.getName());
        product.setDescription(update.getDescription());
        Product saved = productRepository.save(product);
        auditService.logAction("UPDATE_PRODUCT", "Product updated: ID " + id, user);
        return ResponseEntity.ok(saved);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteProduct(@PathVariable Long id, @AuthenticationPrincipal User user) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Product not found"));
        if (!product.getOwner().equals(user) && user.getRole() != com.example.demo.model.Role.ADMIN) {
            throw new AccessDeniedException("Unauthorized");
        }
        productRepository.delete(product);
        auditService.logAction("DELETE_PRODUCT", "Product deleted: ID " + id, user);
        return ResponseEntity.ok("Product deleted");
    }

    private String computeSHA256(String filePath) throws IOException, NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] fileBytes = Files.readAllBytes(Paths.get(filePath));
        md.update(fileBytes);
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
    @PostMapping("/checkIntegrity")
    public ResponseEntity<?> checkIntegrity(
            @AuthenticationPrincipal User user,
            @RequestParam("file") MultipartFile file,
            @RequestParam("productId") Long productId) throws IOException, NoSuchAlgorithmException {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body("File is required");
        }

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new RuntimeException("Product not found"));

        if (!product.getOwner().equals(user) && user.getRole() != com.example.demo.model.Role.ADMIN) {
            throw new AccessDeniedException("Unauthorized");
        }

        String uploadedHash = computeSHA256FromMultipartFile(file);

        if (uploadedHash != null && uploadedHash.equals(product.getFileHash())) {
            auditService.logAction("CHECK_INTEGRITY", "File integrity verified for Product ID " + productId, user);
            return ResponseEntity.ok("File integrity verified");
        } else {
            auditService.logAction("CHECK_INTEGRITY", "File integrity compromised for Product ID " + productId, user);
            return ResponseEntity.status(400).body("File integrity compromised");
        }
    }

    private String computeSHA256FromMultipartFile(MultipartFile file) throws IOException, NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(file.getBytes());
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}