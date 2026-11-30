package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCheckRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemDTO;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListDetail;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListRenameRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListSummary;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.GroceryListService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/** Every route needs a session ({@code SecurityConfig}), so {@code user} is never null here. */
@RestController
@RequestMapping("/api/v1/grocery-lists")
@RequiredArgsConstructor
public class GroceryListController {

    private final GroceryListService groceryListService;

    @GetMapping
    public List<GroceryListSummary> listLists(@AuthenticationPrincipal AuthUser user) {
        return groceryListService.listLists(user.id());
    }

    @PostMapping
    public ResponseEntity<GroceryListDetail> createList(@Valid @RequestBody GroceryListCreateRequest request,
                                                        @AuthenticationPrincipal AuthUser user) {
        var created = groceryListService.createList(request, user.id());
        return ResponseEntity.created(URI.create("/api/v1/grocery-lists/" + created.id())).body(created);
    }

    @GetMapping("/{listId}")
    public GroceryListDetail getList(@PathVariable UUID listId, @AuthenticationPrincipal AuthUser user) {
        return groceryListService.getList(listId, user.id());
    }

    @PutMapping("/{listId}")
    public GroceryListDetail renameList(@PathVariable UUID listId, @Valid @RequestBody GroceryListRenameRequest request,
                                        @AuthenticationPrincipal AuthUser user) {
        return groceryListService.renameList(listId, request.name(), user.id());
    }

    @DeleteMapping("/{listId}")
    public ResponseEntity<Void> deleteList(@PathVariable UUID listId, @AuthenticationPrincipal AuthUser user) {
        groceryListService.deleteList(listId, user.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{listId}/rebuild")
    public GroceryListDetail rebuild(@PathVariable UUID listId, @AuthenticationPrincipal AuthUser user) {
        return groceryListService.rebuild(listId, user.id());
    }

    @PostMapping("/{listId}/items")
    public ResponseEntity<GroceryItemDTO> addItem(@PathVariable UUID listId,
                                                  @Valid @RequestBody GroceryItemCreateRequest request,
                                                  @AuthenticationPrincipal AuthUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(groceryListService.addItem(listId, request, user.id()));
    }

    @PutMapping("/{listId}/items/{itemId}")
    public GroceryItemDTO checkItem(@PathVariable UUID listId, @PathVariable UUID itemId,
                                    @Valid @RequestBody GroceryItemCheckRequest request,
                                    @AuthenticationPrincipal AuthUser user) {
        return groceryListService.checkItem(listId, itemId, request, user.id());
    }

    @DeleteMapping("/{listId}/items/{itemId}")
    public ResponseEntity<Void> removeItem(@PathVariable UUID listId, @PathVariable UUID itemId,
                                           @AuthenticationPrincipal AuthUser user) {
        groceryListService.removeItem(listId, itemId, user.id());
        return ResponseEntity.noContent().build();
    }
}
