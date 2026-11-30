package com.wb.culinaryCode.model.grocery;

import com.wb.culinaryCode.model.recipe.Ingredient;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Either {@code ingredient} or {@code customItemName} is set (a CHECK in the table). */
@Entity
@Getter
@Setter
@Table(name = "grocery_list_items")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GroceryListItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "grocery_list_id")
    private GroceryList groceryList;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id")
    private Ingredient ingredient;

    @Column(name = "custom_item_name")
    private String customItemName;

    private BigDecimal quantity;
    private String unit;
    private String category;

    @Column(name = "is_checked")
    private boolean checked;

    @Column(name = "added_manually")
    private boolean addedManually;

    /** Which planned recipes this line came from. Empty for manual items. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "grocery_list_item_sources", joinColumns = @JoinColumn(name = "grocery_list_item_id"))
    @Builder.Default
    private List<GroceryItemSource> sources = new ArrayList<>();

    public String name() {
        return ingredient != null ? ingredient.getName() : customItemName;
    }
}
