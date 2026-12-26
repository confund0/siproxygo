package com.siproxygo.xmpp.forms;

import android.os.Bundle;
import com.siproxygo.xml.Element;
import com.siproxygo.xml.Namespace;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class Data extends Element {

    public static final String FORM_TYPE = "FORM_TYPE";

    public Data() {
        super("x", Namespace.DATA);
    }

    public List<Field> getFields() {
        ArrayList<Field> fields = new ArrayList<Field>();
        for (Element child : getChildren()) {
            if (child.getName().equals("field") && !FORM_TYPE.equals(child.getAttribute("var"))) {
                fields.add(Field.parse(child));
            }
        }
        return fields;
    }

    public Field getFieldByName(String needle) {
        for (Element child : getChildren()) {
            if (child.getName().equals("field") && needle.equals(child.getAttribute("var"))) {
                return Field.parse(child);
            }
        }
        return null;
    }

    public Field put(String name, String value) {
        Field field = getFieldByName(name);
        if (field == null) {
            field = new Field(name);
            this.addChild(field);
        }
        field.setValue(value);
        return field;
    }

    public void put(String name, Collection<String> values) {
        Field field = getFieldByName(name);
        if (field == null) {
            field = new Field(name);
            this.addChild(field);
        }
        field.setValues(values);
    }

    public void setFormType(final String formType) {
        final var field = this.put(FORM_TYPE, formType);
        field.setAttribute("type", "hidden");
    }

    public String getValue(String name) {
        Field field = this.getFieldByName(name);
        return field == null ? null : field.getValue();
    }

    public String getTitle() {
        return findChildContent("title");
    }

    public static Data create(String type, Bundle bundle) {
        Data data = new Data();
        data.setFormType(type);
        data.setAttribute("type", "submit");
        for (String key : bundle.keySet()) {
            data.put(key, bundle.getString(key));
        }
        return data;
    }
}
