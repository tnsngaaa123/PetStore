package com.example.petstore.ui;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.ContextThemeWrapper;

import com.example.petstore.R;
import com.example.petstore.adapter.CartAdapter;
import com.example.petstore.room.CartItem;
import com.example.petstore.utils.DialogActions;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ShopUiTest {

    private Context context(boolean night) {
        Context app = RuntimeEnvironment.getApplication();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.uiMode =
                (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (night
                                ? Configuration.UI_MODE_NIGHT_YES
                                : Configuration.UI_MODE_NIGHT_NO);
        return new ContextThemeWrapper(
                app.createConfigurationContext(config), R.style.Theme_PetStore);
    }

    private View layout(int id, Context context) {
        View root = LayoutInflater.from(context).inflate(id, null);
        root.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 640);
        return root;
    }

    @Test
    public void categoryColorsAreDifferentInBothThemes() {
        for (boolean night : new boolean[] {false, true}) {
            View root = layout(R.layout.fragment_store, context(night));
            Chip food = root.findViewById(R.id.btnCatFood),
                    drink = root.findViewById(R.id.btnCatDrink);
            assertNotEquals(
                    food.getChipBackgroundColor().getDefaultColor(),
                    drink.getChipBackgroundColor().getDefaultColor());
            assertNotEquals(food.getCurrentTextColor(), drink.getCurrentTextColor());
        }
    }

    @Test
    public void cartShortcutIsToTheLeftOfTheNotificationBell() {
        View root = layout(R.layout.activity_home, context(false));
        android.graphics.Rect cart = new android.graphics.Rect(),
                bell = new android.graphics.Rect();
        ((ViewGroup) root)
                .offsetDescendantRectToMyCoords(root.findViewById(R.id.btnHeaderCart), cart);
        ((ViewGroup) root)
                .offsetDescendantRectToMyCoords(root.findViewById(R.id.btnNotificationBell), bell);
        assertTrue(cart.left < bell.left);
    }

    @Test
    public void voucherActionsStayEqualAndHaveSpaceAboveThem() {
        View root = layout(R.layout.activity_voucher, context(false));
        View remove = root.findViewById(R.id.btnRemoveVoucher),
                apply = root.findViewById(R.id.btnConfirmVoucher);
        remove.setVisibility(View.VISIBLE);
        root.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 640);
        assertEquals(remove.getWidth(), apply.getWidth());
        assertEquals(remove.getHeight(), apply.getHeight());
        assertTrue(
                ((ViewGroup.MarginLayoutParams) ((View) remove.getParent()).getLayoutParams())
                                .topMargin
                        >= 12);
    }

    @Test
    public void destructiveDialogActionIsRedTextWithTransparentFill() {
        Context context = context(false);
        AlertDialog dialog =
                DialogActions.showDanger(
                        new MaterialAlertDialogBuilder(context)
                                .setTitle("Đăng xuất?")
                                .setNegativeButton("Ở lại", null)
                                .setPositiveButton("Đăng xuất", null));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        MaterialButton button = (MaterialButton) dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        assertEquals(context.getColor(R.color.pet_danger), button.getCurrentTextColor());
        assertEquals(
                0, android.graphics.Color.alpha(button.getBackgroundTintList().getDefaultColor()));
        dialog.dismiss();
    }

    @Test
    public void quickCartSupportsQuantityChangesAndRemoval() {
        final int[] changes = {0}, removed = {0};
        CartAdapter adapter =
                new CartAdapter(
                        new CartAdapter.Actions() {

                            public void select(CartItem item, boolean checked) {}

                            public void open(CartItem item) {}

                            public void changeQuantity(CartItem item, int quantity) {
                                changes[0] = quantity;
                            }

                            public void remove(CartItem item) {
                                removed[0]++;
                            }
                        },
                        true);
        CartItem item = new CartItem();
        item.productName = "Thức ăn cho mèo";
        item.productFirestoreId = "food";
        item.imageUrl = "";
        item.quantity = 2;
        item.stock = 3;
        item.price = 10000;
        adapter.show(java.util.Collections.singletonList(item), false);
        LinearLayout parent = new LinearLayout(context(false));
        androidx.recyclerview.widget.RecyclerView.ViewHolder holder =
                adapter.createViewHolder(parent, 0);
        bind(adapter, holder);
        holder.itemView.findViewById(R.id.btnIncrease).performClick();
        assertEquals(3, changes[0]);
        holder.itemView.findViewById(R.id.btnDecrease).performClick();
        assertEquals(1, changes[0]);
        holder.itemView.findViewById(R.id.btnRemoveCartItem).performClick();
        assertEquals(1, removed[0]);
        assertEquals(View.GONE, holder.itemView.findViewById(R.id.cbItemCart).getVisibility());
        item.quantity = 3;
        adapter.show(java.util.Collections.singletonList(item), false);
        bind(adapter, holder);
        assertFalse(holder.itemView.findViewById(R.id.btnIncrease).isEnabled());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void bind(
            CartAdapter adapter, androidx.recyclerview.widget.RecyclerView.ViewHolder holder) {
        ((androidx.recyclerview.widget.RecyclerView.Adapter) adapter).bindViewHolder(holder, 0);
    }
}
