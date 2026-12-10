/******************************************************************************
 * Copyright (c) 2026 valo.media GmbH                                         *
 * All rights reserved.                                                       *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU Affero General Public License as             *
 * published by the Free Software Foundation, either version 3 of the         *
 * License, or (at your option) any later version.                            *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU Affero General Public License for more details.                        *
 *                                                                            *
 * You should have received a copy of the GNU Affero General Public License   *
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.     *
 ******************************************************************************/

package com.android.billingclient.api

import org.json.JSONArray
import org.json.JSONObject

fun subscriptionPurchase(
    productId: String,
    token: String = "test-purchase",
    pending: Boolean = false,
    acknowledged: Boolean = false,
    autoRenewing: Boolean = true,
    suspended: Boolean = false
): Purchase = Purchase(
    JSONObject()
        .put("productIds", JSONArray(listOf(productId)))
        .put("purchaseToken", token)
        // The wire value for pending is 4, not PurchaseState.PENDING (2).
        .put("purchaseState", if (pending) 4 else 0)
        .put("acknowledged", acknowledged)
        .put("autoRenewing", autoRenewing)
        .put("suspended", suspended)
        .toString(),
    "test-signature"
)
