package app.shop.web.customers;

import app.shop.vehicle.Plate;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleData;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.validation.Errors;

public class VehicleForm {

    static final String PLATE_FORMAT_MESSAGE = "Plaka 2-10 harf ve rakamdan oluşmalı, ör. 34 ABC 123";

    @NotBlank(message = "Plaka boş olamaz")
    private String plate;

    @Size(max = 200, message = "Araç açıklaması en fazla 200 karakter olabilir")
    private String description;

    @Size(max = 30, message = "Lastik ebadı en fazla 30 karakter olabilir")
    private String tireSize;

    @Size(max = 1000, message = "Not en fazla 1000 karakter olabilir")
    private String note;

    public static VehicleForm from(Vehicle vehicle) {
        VehicleForm form = new VehicleForm();
        form.plate = Plate.format(vehicle.getPlate());
        form.description = vehicle.getDescription();
        form.tireSize = vehicle.getTireSize();
        form.note = vehicle.getNote();
        return form;
    }

    public void validate(Errors errors) {
        if (plate != null && Plate.normalize(plate).isEmpty()) {
            errors.rejectValue("plate", "invalid", PLATE_FORMAT_MESSAGE);
        }
    }

    public VehicleData toVehicleData() {
        return new VehicleData(Plate.normalize(plate).orElseThrow(), description, tireSize, note);
    }

    public String getPlate() {
        return plate;
    }

    public void setPlate(String plate) {
        this.plate = plate;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getTireSize() {
        return tireSize;
    }

    public void setTireSize(String tireSize) {
        this.tireSize = tireSize;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

}
