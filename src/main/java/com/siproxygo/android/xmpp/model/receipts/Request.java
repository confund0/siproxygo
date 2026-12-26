package com.siproxygo.android.xmpp.model.receipts;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.DeliveryReceiptRequest;

@XmlElement
public class Request extends DeliveryReceiptRequest {

    public Request() {
        super(Request.class);
    }
}
